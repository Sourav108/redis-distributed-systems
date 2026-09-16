# Phase 6: TTL & Expiration Mechanics

---

## 1. The Core Misconception: Real-Time vs. Scheduled Expiration

> **The Big Interview Trap:** *"When a key's TTL reaches zero, Redis deletes it from memory immediately."*  
> **The Truth:** **False.** Redis does **not** attach an OS timer to each key. Real-time deletion of millions of individual keys would destroy CPU performance.

---

## 2. The Dual Expiration Engine: Passive + Active

Redis uses a combination of two algorithms to evict expired keys:

```
                  ┌───────────────────────────────────────────────┐
                  │                 Client Request                │
                  └───────────────────────┬───────────────────────┘
                                          │
                                   1. [GET key]
                                          │
                                          ▼
                                   [Passive Check]
                                 Is Key TTL Expired?
                                    /           \
                              YES  /             \  NO
                                  ▼               ▼
                           [Delete Key]     [Return Value]
                           [Return (nil)]
```

### A. Passive (Lazy) Expiration:
* When a client issues a command on a key (`GET`, `HGET`, `EXISTS`), Redis inspects the key’s expiration timestamp before executing the command.
* If expired: Redis deletes the key from the dictionary immediately, synthesizes a `DEL` command, and returns `(nil)`.
* **The Flaw:** If an expired key is never accessed again by any client, lazy expiration will **never** reclaim its RAM.

### B. Active (Periodic) Expiration:
To clean up unread keys, Redis runs an active background sweep inside `serverCron` (default: **10 times per second / 10 Hz**):
1. Samples **20 random keys** from the dictionary of keys with an expiration set.
2. Checks and deletes all keys found to be expired.
3. If **more than 25%** (5 out of 20) of the sampled keys were expired, Redis loops and immediately repeats Step 1.
4. **Safety Brake:** Redis caps this loop to a maximum CPU time limit (typically $25\text{ ms}$) to prevent starvation of user requests on the single-threaded event loop.

---

## 3. The Production Risk: The Expiration Cascade

```
00:00:00 AM ──► 1,000,000 keys expire at the exact same second
                 │
                 ▼
     [Active Expiration Loop Stalls Main Thread]
                 │
                 ▼
     [Latency Spikes for Normal GET/SET Requests]
```

* If an application sets 1,000,000 keys with the exact same TTL (e.g., `EXPIRE key 3600` at midnight):
* The active expiration loop repeatedly hits $> 25\%$ expired keys and burns its max $25\text{ms}$ CPU time slice every cycle.
* Normal user commands experience head-of-line blocking and latency spikes.
* **The Production Fix (TTL Jitter):** Always add random entropy to cache TTLs:
  $$\text{TTL} = \text{BaseTTL} + \text{Random}(0, \text{JitterSeconds})$$
  Example: `3600 + Random(0, 300)` spreads the expiration window evenly over 5 minutes.

---

## 4. Expiration Interaction with Persistence & Replication

Interviewers frequently test the intersection of expiration and distributed state:

### A. Master / Replica Behavior
* **Replicas DO NOT expire keys independently.**
* When a key expires on the Primary, the Primary generates a synthetic `DEL` command and pushes it down the replication stream to all replicas.
* *Edge Case:* If replication lag is high, reading from a read-replica can return logically expired data if the synthetic `DEL` has not yet arrived (mitigated in Redis 3.2+ by having replicas check logical TTL on read without physically deleting the key).

### B. RDB Snapshots & AOF Logs
* **RDB Save (`BGSAVE`):** Expired keys are **omitted** from the snapshot.
* **RDB Restore:** When a master loads an RDB file, it ignores expired keys. When a replica loads an RDB, it loads everything (relying on the master to issue subsequent syncs).
* **AOF:** When a key expires, Redis appends a synthetic `DEL key` to the append-only file.

---

## 5. SDE-2 Diagnostic Scenario

### Scenario: High Memory Footprint on Idle Cluster
* You write session tokens to Redis with a 2-hour TTL.
* Traffic subsides. `INFO memory` reports `used_memory` has remained high and flat, even though 3 hours have passed and all sessions should have expired.
1. **Why memory is not reclaimed:** Because traffic ceased, **passive expiration** was never triggered (no client read requests arrived). Furthermore, **active periodic expiration** only samples 20 keys at 10Hz; if you have millions of inactive keys and no incoming traffic, dead keys linger in RAM.
2. **What happens on `SCAN`:** When `SCAN` traverses the keyspace, Redis executes the lazy expiration check on each visited key. Every expired key visited by `SCAN` is immediately deleted, causing `used_memory` to rapidly drop.
