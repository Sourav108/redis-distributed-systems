# Phase 4: Redis CLI — Essential & Diagnostic Commands

---

## 1. Atomic Primitives: Modern String Commands

### The Classic Anti-Pattern vs. Modern Atomic Standard
```text
-- THE JUNIOR ANTI-PATTERN (Race condition! Deadlock if process crashes between commands)
SETNX lock:order:100 "client_uuid"
EXPIRE lock:order:100 30

-- THE MODERN SENIOR STANDARD (Atomic in 1 command)
SET lock:order:100 "client_uuid" NX EX 30
```
* `NX`: Only set if key does **not** already exist (Distributed lock acquire).
* `XX`: Only set if key **already** exists (Safe cache update).
* `EX <sec>` / `PX <ms>`: Sets expiration atomically.

### Modern Redis 6.2+ Primitives
* `GETDEL key`: Atomically reads the value and deletes the key in **1 network round-trip**. Perfect for single-use OTP tokens.
* `GETEX key EX 60`: Atomically reads the value and updates its TTL. Perfect for sliding-window session renewal without extra round-trips.

---

## 2. The Production Sin: `KEYS` vs. `SCAN`

```
┌───────────────────┬────────────────────────────────────────┬────────────────────────────────────────┐
│ Dimension         │ KEYS pattern                           │ SCAN cursor [MATCH pattern] [COUNT N]  │
├───────────────────┼────────────────────────────────────────┼────────────────────────────────────────┤
│ Complexity        │ O(N) where N is all keys in database   │ O(1) per step; O(N) across full scan   │
│ Event Loop Impact │ Blocks main thread for seconds         │ Non-blocking; returns batch & cursor   │
│ Production Status │ Strictly Banned (rename-command KEYS "")│ Safe for operational scripts           │
└───────────────────┴────────────────────────────────────────┴────────────────────────────────────────┘
```

#### How `SCAN` Works Under the Hood: Reverse-Binary Cursor
```text
SCAN 0 MATCH user:* COUNT 100
--> Returns: ["17", ["user:1", "user:9", ...]]

SCAN 17 MATCH user:* COUNT 100
--> Returns: ["0", ["user:42", ...]]  <-- 0 cursor indicates completion
```
* **Why Reverse-Binary?** Redis hash tables resize dynamically (rehashing: shrinking or doubling bucket counts). Traversal via reverse-binary bits ensures that even if Redis doubles its hash table buckets mid-scan, keys are neither duplicated excessively nor missed.

---

## 3. Operational & Diagnostic Commands Runbook

```
┌─────────────────┬────────────────────────────────────────────────────────────┐
│ Command         │ Production Purpose & Interview Usage                       │
├─────────────────┼────────────────────────────────────────────────────────────┤
│ INFO            │ Returns server stats. Key sections:                        │
│                 │ • INFO memory: used_memory_rss, mem_fragmentation_ratio    │
│                 │ • INFO clients: connected_clients, blocked_clients         │
│                 │ • INFO stats: total_connections_received, rejected_conn    │
│                 │ • INFO replication: role, connected_slaves, repl_backlog   │
├─────────────────┼────────────────────────────────────────────────────────────┤
│ SLOWLOG GET <N> │ Inspects the internal ring buffer of commands that         │
│                 │ exceeded slowlog-log-slower-than (default: 10,000µs / 10ms)│
├─────────────────┼────────────────────────────────────────────────────────────┤
│ MEMORY USAGE <k>│ Returns bytes consumed by a key (data + internal metadata) │
├─────────────────┼────────────────────────────────────────────────────────────┤
│ CLIENT LIST     │ Lists every open connection, IP, idle time, and pending    │
│                 │ output buffer bytes (crucial for finding connection leaks) │
├─────────────────┼────────────────────────────────────────────────────────────┤
│ CLIENT KILL     │ Terminates a rogue or runaway client connection            │
├─────────────────┼────────────────────────────────────────────────────────────┤
│ CONFIG GET/SET  │ Inspects/updates runtime configs without restarting        │
│                 │ (e.g., CONFIG SET maxmemory-policy allkeys-lru)           │
└─────────────────┴────────────────────────────────────────────────────────────┘
```

---

## 4. SDE-2 Diagnostic Scenario

### Scenario: Client application throws `Pool exhausted`, while Redis reports 9,980 connected clients.
1. **Client Pool Exhaustion vs Server Maxclients:**
   * **Client-side pool exhaustion (`Pool exhausted`):** The application's local connection pool (e.g., Lettuce or Hikari) has exhausted its max active connections. Requests block waiting for a connection to be returned.
   * **Server-side `maxclients` limit:** Redis has reached its hard limit (default 10,000). Redis itself rejects new incoming TCP handshakes with `ERR max number of clients reached`.
2. **Triage via CLI:** Run `CLIENT LIST`. Inspect:
   * `addr`: Groups connections by IP (identifies misbehaving microservice instances).
   * `age`: How long the connection has been open.
   * `idle`: Inactive time without sending a command. If `idle` $\approx$ `age` across thousands of connections, you have an unclosed connection leak in the application code.
