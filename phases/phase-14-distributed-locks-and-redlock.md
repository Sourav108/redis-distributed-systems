# Phase 14: Distributed Locks & The Redlock Debate

---

## 1. The Anatomy of a Safe Single-Instance Lock

To lock a shared resource in Redis safely, you must satisfy three requirements:
1. **Mutual Exclusion:** Only one client can hold the lock at any time.
2. **Deadlock Freedom:** The lock must eventually expire, even if the holding client crashes.
3. **Safe Release:** A client must **never release a lock held by someone else**.

```
┌─────────────────────────────────────────────────────────────────────────────┐
│ 1. ACQUIRE ATOMICALLY                                                      │
│    SET lock:order:100 "<unique_client_token>" NX PX 10000                   │
│    • NX: Only set if key does not exist                                     │
│    • PX 10000: Set TTL of 10,000 milliseconds (deadlock safety)             │
│    • Value: Cryptographically unique string (UUID + ThreadID)               │
└─────────────────────────────────────────────────────────────────────────────┘
```

---

## 2. Why `DEL lock:order:100` is a Critical Bug

Consider this classic race condition:

```
Client A                          Redis Server                       Client B
   │                                   │                                │
   ├─── Acquire lock (TTL 10s) ───────►│ Lock: "TokenA"                 │
   │                                   │                                │
   ├─── Enters 12s GC Pause            │                                │
   │    or slow DB write...            │                                │
   │                                   │ 10s passes: Lock EXPIRES!      │
   │                                   │                                │
   │                                   │◄─── Acquire lock (TTL 10s) ────┤
   │                                   │     Lock: "TokenB"             │
   │                                   │                                │
   ├─── Wakes up from GC Pause         │                                │
   ├─── DEL lock:order:100 ───────────►│ Key DELETED!                   │
   │                                   │ (Client A just deleted         │
   │                                   │  Client B's active lock!)      │
   │                                   │                                │
   │                                   │◄─── Client C acquires lock! ───┤
   │                                   │ (Now B and C are BOTH running!)│
```

### The Safe Release: Atomic Lua Script
Verify that the token inside Redis matches your token **before** deleting:

```lua
-- KEYS[1] = lock key
-- ARGV[1] = client's unique token
if redis.call("get", KEYS[1]) == ARGV[1] then
    return redis.call("del", KEYS[1])
else
    return 0
end
```
Because Redis executes Lua scripts **atomically**, no other command can interleave between the `get` and the `del`.

---

## 3. The Watchdog Pattern (Lock Renewal)

* **The Problem:** You set a lock TTL of 10 seconds, but a batch task takes 14 seconds. The lock expires mid-execution, breaking mutual exclusion.
* **The Production Solution (Redisson Watchdog):**
  * When a lock is acquired, the client starts a background daemon thread (Watchdog).
  * Every $\frac{1}{3} \times \text{TTL}$ (e.g., every 3.3 seconds), the Watchdog sends an atomic `PEXPIRE` command to extend the lock back to 10 seconds.
  * When the main application thread finishes, it shuts down the Watchdog and deletes the lock.
  * If the application crashes, the Watchdog dies, and the lock naturally expires after 10 seconds.

---

## 4. The Master-Replica Failover Flaw

Even with `SET NX PX` and Lua release, a standard Redis Primary-Replica setup **fails mutual exclusion under master crashes**:

```
1. Client A acquires lock on Master.
2. Master crashes BEFORE the async replication propagates the lock to Replica.
3. Sentinel promotes Replica to Master.
4. Replica has NO RECORD of the lock!
5. Client B requests the lock from New Master -> ACQUIRED!
──► Client A and Client B both believe they hold the lock simultaneously.
```

---

## 5. The Redlock Algorithm & Martin Kleppmann's Critique

To solve the replication failover issue, Salvatore Sanfilippo created **Redlock**:
1. Deploy $N$ **completely independent** Redis masters (typically $N = 5$) with **no replication and no Sentinel**.
2. Client gets current timestamp $T_1$.
3. Client tries to acquire lock on all 5 nodes sequentially using `SET NX PX` with a very short timeout (e.g., $5\text{ ms}$).
4. Lock is successfully acquired **if and only if**:
   * Acquired on a **majority of nodes** ($\ge 3$ of 5).
   * Total elapsed time $T_2 - T_1 < \text{Lock Validity Time}$.

### Kleppmann's 3 Fatal Counter-Points:
1. **Asynchronous Pauses (GC / Page Faults):** No matter how many Redis nodes you have, a client can experience a GC pause *after* acquiring the lock. When it wakes up, the lock is expired, and it performs a stale, corrupting write.
2. **Clock Drift:** Redlock assumes nodes agree on the passage of time. If an NTP sync or hardware glitch jumps a node's clock forward, locks expire prematurely.
3. **The Fencing Token Solution:**
   * Safe distributed locking requires the storage layer (DB) to enforce **Fencing Tokens** (monotonically increasing version numbers).
   * If Client 1 gets Token 33 and Client 2 gets Token 34: Storage accepts 34, but rejects Client 1's write with 33 because $33 < 34$.
   * **The Punchline:** *If your database is capable of enforcing fencing tokens, you didn't need a complex multi-master Redlock algorithm in the first place.*

---

## 6. Senior Architect Conclusion: When to Use What

```
┌───────────────────────────┬────────────────────────────────────────────────────────┐
│ Use Case                  │ Recommended Architecture                               │
├───────────────────────────┼────────────────────────────────────────────────────────┤
│ Efficiency & Dedup        │ Single-instance / Cluster Redis Lock (`SET NX PX` +   │
│ (Avoid duplicate work,    │ Lua release or Redisson). Acceptable if rare failover  │
│  e.g., sending 2 emails)  │ causes duplicate execution.                            │
├───────────────────────────┼────────────────────────────────────────────────────────┤
│ Correctness & Money       │ Do NOT rely solely on Redis locks.                     │
│ (Ledger transfers, stock, │ Use Relational DB ACID row locks (`SELECT FOR UPDATE`),│
│  ticket allocation)       │ Optimistic Versioning (`version = version + 1`),       │
│                           │ or consensus engines (ZooKeeper / etcd with fencing).  │
└───────────────────────────┴────────────────────────────────────────────────────────┘
```
