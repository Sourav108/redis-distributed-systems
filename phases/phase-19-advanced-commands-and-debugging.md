# Phase 19: Advanced Commands & Production Debugging Runbooks

---

## 1. Advanced Diagnostic Command Suite

```
┌─────────────────────────┬────────────────────────────────────────────────────────────┐
│ Command                 │ Production Purpose & Engineering Significance              │
├─────────────────────────┼────────────────────────────────────────────────────────────┤
│ SCAN / SSCAN / HSCAN    │ Cursor-based non-blocking iteration over keys or elements. │
│                         │ Never blocks the single thread like KEYS or SMEMBERS.      │
├─────────────────────────┼────────────────────────────────────────────────────────────┤
│ MEMORY USAGE <key>      │ Returns exact memory allocation (bytes) including metadata.│
├─────────────────────────┼────────────────────────────────────────────────────────────┤
│ MEMORY DOCTOR           │ Outputs human-readable diagnosis of fragmentation, big keys│
│                         │ and memory allocation efficiency.                          │
├─────────────────────────┼────────────────────────────────────────────────────────────┤
│ OBJECT ENCODING <key>   │ Reveals internal C encoding (embstr, listpack, skiplist).  │
├─────────────────────────┼────────────────────────────────────────────────────────────┤
│ CLIENT LIST             │ Inspects open connections, IP addresses, idle times, and   │
│                         │ pending output buffer memory (omem).                       │
├─────────────────────────┼────────────────────────────────────────────────────────────┤
│ CLIENT KILL <ip:port>   │ Forcibly closes rogue or leaking microservice connections. │
├─────────────────────────┼────────────────────────────────────────────────────────────┤
│ SLOWLOG GET <N>         │ Queries slow command ring buffer without adding CPU load.  │
├─────────────────────────┼────────────────────────────────────────────────────────────┤
│ LATENCY DOCTOR          │ Analyzes internal latency engine spikes and root causes.   │
└─────────────────────────┴────────────────────────────────────────────────────────────┘
```

---

## 2. Production Incident Runbooks

### Runbook 1: Diagnosing High Latency (>50ms)
```
1. Run SLOWLOG GET 10
   • Check for O(N) operations: KEYS, SMEMBERS, HGETALL on massive keys.
   • Check for slow Lua scripts.
2. Check INFO commandstats
   • Check cmdstat_<command>: calls, total_time, usec_per_call.
3. Check INFO clients
   • Look for blocked_clients (clients stuck on BLPOP or BRPOP).
4. Inspect Network Latency
   • Run redis-cli --latency -h host -p 6379 to verify if network RTT is degraded.
5. NEVER RUN MONITOR!
   • Streaming commands to stdout degrades server throughput by 50%+.
```

### Runbook 2: Diagnosing High Memory (>90%) & Eviction Spikes
```
1. Run INFO memory
   • Compare used_memory (data) vs used_memory_rss (OS physical allocation).
   • Check mem_fragmentation_ratio:
     - If > 1.5: OS holds memory freed by Jemalloc. Fix: CONFIG SET activedefrag yes.
2. Run redis-cli --bigkeys
   • Finds the largest String, Hash, Set, and List in the keyspace.
3. Safe Deletion:
   • If a 10GB rogue key is identified, NEVER execute DEL!
   • Run UNLINK <big_key> to deallocate memory asynchronously in a background thread.
```

### Runbook 3: Diagnosing Connection Explosions
```
1. Run INFO clients
   • Inspect connected_clients vs maxclients.
2. Run CLIENT LIST | awk '{print $2}' | sort | uniq -c | sort -nr
   • Aggregates connection count by source IP to locate leaking microservice instances.
3. Inspect idle vs age
   • If idle is within 5 seconds of age across thousands of sockets, connections are
     being created and abandoned without being returned to the application pool.
```

### Runbook 4: Diagnosing Replication Lag
```
1. Run INFO replication on Master
   • Check connected_slaves and master_repl_offset.
2. Run INFO replication on Replica
   • Check master_link_status (up/down).
   • Compare master_repl_offset with slave_repl_offset:
     Replication Lag = master_repl_offset - slave_repl_offset (bytes).
3. If lag exceeds repl-backlog-size:
   • The backlog ring overflows, forcing the replica into an expensive Full Resync
     (BGSAVE fork + RDB transfer).
   • Fix: Increase repl-backlog-size to 256MB+.
```
