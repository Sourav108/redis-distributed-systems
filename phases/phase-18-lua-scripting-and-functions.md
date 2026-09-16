# Phase 18: Lua Scripting & Redis Functions

---

## 1. Why Lua: Server-Side Atomic Execution

```
┌─────────────────────┬───────────────────┬──────────────────┬────────────────────────┐
│ Pattern             │ Network RTTs      │ Contention Cost  │ Atomicity Guarantee    │
├─────────────────────┼───────────────────┼──────────────────┼────────────────────────┤
│ Application-Side    │ 2+ RTTs           │ Race conditions; │ None (unless using     │
│ Read-Modify-Write   │                   │ lost updates     │ distributed locks)     │
├─────────────────────┼───────────────────┼──────────────────┼────────────────────────┤
│ WATCH / MULTI / EXEC│ Multiple RTTs     │ High abort/retry │ Optimistic atomicity   │
│ (OCC)               │ on retry loop     │ rate under load  │ (Rollback on conflict) │
├─────────────────────┼───────────────────┼──────────────────┼────────────────────────┤
│ Lua Script /        │ **Exactly 1 RTT** │ **Zero retries** │ **Absolute Atomicity** │
│ Redis Functions     │                   │ (Executes in RAM)│ (Blocks main thread)   │
└─────────────────────┴───────────────────┴──────────────────┴────────────────────────┘
```

When you execute a Lua script in Redis:
* The entire script executes **atomically on the single main thread**.
* No other command or script can interleave during its execution.
* The script executes in **1 network round-trip**, completely eliminating client-side network round-trips for multi-step mutations.

---

## 2. `EVAL` vs. `EVALSHA` vs. Redis Functions (7.0+)

### A. `EVAL`: Ad-Hoc Scripting
Transmits the full Lua source code over the network on every invocation:
```text
EVAL "return redis.call('get', KEYS[1])" 1 mykey
```

### B. `EVALSHA`: Pre-Compiled Caching
1. Upload script once via `SCRIPT LOAD`:
   ```text
   SCRIPT LOAD "return redis.call('get', KEYS[1])"
   --> Returns SHA1: "c064...89e"
   ```
2. Subsequent executions send only the 40-character SHA1 hash:
   ```text
   EVALSHA c064...89e 1 mykey
   ```
   *(Spring Data Redis handles this automatically: it tries `EVALSHA`, and if Redis returns `NOSCRIPT`, it uploads the script via `SCRIPT LOAD` and retries).*

### C. Redis Functions (Redis 7.0+ Breakthrough)
* **The Problem with `EVALSHA`:** Scripts live only in transient memory; a restart or failover purges them, causing `NOSCRIPT` bursts.
* **The Solution (Functions):** Functions are **first-class database entities**:
  * Uploaded via `FUNCTION LOAD`.
  * Persisted into **RDB snapshots** and **AOF logs**.
  * Replicated natively to replicas and cluster nodes.

---

## 3. Production Lua Scripts

### A. Sliding-Window Rate Limiter
```lua
local key = KEYS[1]
local now = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local limit = tonumber(ARGV[3])
local clearBefore = now - window

-- 1. Remove timestamps older than sliding window
redis.call('ZREMRANGEBYSCORE', key, 0, clearBefore)

-- 2. Count requests inside the window
local currentRequests = redis.call('ZCARD', key)

if currentRequests < limit then
    redis.call('ZADD', key, now, now)
    redis.call('PEXPIRE', key, window)
    return 1 -- ALLOWED
else
    return 0 -- REJECTED (HTTP 429)
end
```

### B. Safe Lock Release
```lua
if redis.call("get", KEYS[1]) == ARGV[1] then
    return redis.call("del", KEYS[1])
else
    return 0
end
```

### C. Atomic Flash Sale Inventory Reservation
```lua
local currentStock = tonumber(redis.call('get', KEYS[1]) or '0')
local requestedQty = tonumber(ARGV[1])

if currentStock >= requestedQty then
    redis.call('decrby', KEYS[1], requestedQty)
    return currentStock - requestedQty -- Success: remaining stock
else
    return -1 -- Out of stock
end
```

---

## 4. Fatal Production Gotchas with Lua

1. **The Single-Thread Freeze:** A Lua script with an infinite loop or heavy $O(N)$ computation freezes the Redis server.
   * Controlled by `lua-time-limit 5000` (5 seconds). After 5 seconds, Redis accepts only `SCRIPT KILL` (if no writes occurred) or `SHUTDOWN NOSAVE` (if writes occurred).
2. **Cluster Cross-Slot Rules Apply:** If a Lua script touches multiple keys, **all keys must hash to the exact same hash slot** (using `{...}` hash tags), or Redis returns `CROSSSLOT`.
3. **No Dynamic Time Operations (Older Redis Versions):** In older Redis versions, calling non-deterministic commands like `TIME` or `SRANDMEMBER` before write commands was prohibited to prevent replication desynchronization.
