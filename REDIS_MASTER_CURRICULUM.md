# The Complete Redis & Distributed Systems Master Curriculum
### For SDE-2 and Senior Backend Software Engineers

---

## Table of Contents
1. **Introduction & Architectural Philosophy**
2. **Phase 0: Calibration & Baseline Assessment**
3. **Phase 1: Redis Fundamentals & Motivation**
4. **Phase 2: Redis Architecture & Threading Model**
5. **Phase 3 & 4: CLI Essentials & Production Diagnostic Commands**
6. **Phase 5: Data Types & Internal Encodings (Deep Dive)**
7. **Phase 6: TTL & Expiration Mechanics**
8. **Phase 7: Memory Management & Eviction Policies**
9. **Phase 8: Atomicity, Transactions & Concurrency**
10. **Phase 9: Redis as a Distributed Cache**
11. **Phase 10: Redis + Spring Boot & Connection Drivers**
12. **Phase 11: Redis Persistence (RDB, AOF, Hybrid & Copy-on-Write)**
13. **Phase 12: High Availability (Replication & Sentinel)**
14. **Phase 13: Redis Cluster (Sharding & Hash Slots)**
15. **Phase 14: Distributed Locks & The Redlock Debate**
16. **Phase 15: Redis Pub/Sub Architecture & Limits**
17. **Phase 16: Redis Streams & Distributed Messaging**
18. **Phase 17: Pipelining, Batching & Client-Side Caching**
19. **Phase 18: Lua Scripting & Redis Functions**
20. **Phase 19: Production Debugging & Incident Runbooks**
21. **Phase 20: Security, ACLs & Cluster Hardening**
22. **Phase 21: Production Operations & Capacity Sizing**
23. **Phase 21b: Managed Redis in the Cloud (AWS ElastiCache vs. MemoryDB)**
24. **Phase 22: The 18 Production System Designs**
25. **Technology Matrix: Redis vs. Other Data Systems**
26. **The Final Capstone Assessment & Master Solutions**

---

# 1. Architectural Philosophy

This curriculum follows a strict, repeatable learning structure:
$$\textbf{UNDERSTAND} \longrightarrow \textbf{VISUALIZE} \longrightarrow \textbf{IMPLEMENT} \longrightarrow \textbf{BREAK} \longrightarrow \textbf{OPTIMIZE} \longrightarrow \textbf{DESIGN} \longrightarrow \textbf{INTERVIEW}$$

In Senior Backend and Distributed Systems interviews, candidates fail not because they cannot recite Redis commands, but because they fail to explain:
1. What happens when the network partitions.
2. Where memory overhead and latency actually originate.
3. How operating system primitives (e.g., `fork`, `epoll`, page tables) interact with in-memory execution.
4. How to make explicit consistency vs. availability trade-offs (CAP theorem).

---

# Phase 0: Calibration & Baseline Assessment

Before diving into systems, calibrate across these 6 core pillars (Scale: 1 to 5):
1. **Data Structures & Encodings:** Strings, Hashes, Lists, Sets, Sorted Sets, Bitmaps, HyperLogLog, Streams.
2. **Cache Patterns:** Cache-Aside, Write-Through, Write-Behind, Stampede, Avalanche, Penetration.
3. **Transactions & Concurrency:** `MULTI`/`EXEC`/`WATCH`, OCC, no-rollback semantics.
4. **Persistence & HA:** RDB vs AOF vs Hybrid, Sentinel quorum vs majority, Cluster 16,384 hash slots.
5. **Distributed Locks:** `SET NX EX`, token verification, Lua safe release, Redlock & Kleppmann critique.
6. **Operations & Cloud:** AWS ElastiCache vs MemoryDB, memory sizing equations, incident triage runbooks.

---

# Phase 1: Redis Fundamentals & Motivation

### 1. The Core Problem: The Relational Disk I/O Wall
In traditional relational databases (PostgreSQL, MySQL), data lives primarily on disk structured in B-Trees or LSM-Trees.
* **Latency Gap:** NVMe SSD random I/O takes $\approx 100\mu\text{s} - 1\text{ms}$. RAM memory access takes $\approx 100\text{ns}$ ($1,000\times - 10,000\times$ faster).
* **Concurrency Contention:** High QPS ($>50\text{k}$) burns CPU cycles on page latching, WAL serialization, and row-level locks.
* **LLOOGG (2009):** Salvatore Sanfilippo created Redis (Remote Dictionary Server) when MySQL couldn't handle real-time write rates for web log analytics.

### 2. The 4 Roles of Redis in Modern Architecture
```
                  ┌───────────────────────────────────────────────┐
                  │              Backend Microservices            │
                  └───────┬───────────────┬───────────────┬───────┘
                          │               │               │
            [1. Cache]    │ [2. Coord]    │ [3. Store]    │ [4. Broker]
                          ▼               ▼               ▼               ▼
     ┌───────────────────────┐ ┌─────────────┐ ┌─────────────┐ ┌─────────────┐
     │ Cache-Aside (Catalog) │ │ Dist. Lock  │ │ User Cart   │ │ Pub/Sub /   │
     │ Read Latency < 1ms    │ │ Rate Limit  │ │ Leaderboard │ │ Streams     │
     └───────────────────────┘ └─────────────┘ └─────────────┘ └─────────────┘
```

### 3. Redis vs. Memcached
| Dimension | **Redis** | **Memcached** |
| :--- | :--- | :--- |
| **Data Structures** | Rich (Strings, Hashes, Lists, Sets, ZSets, Streams, Bitmaps) | Pure key-value Strings / Blobs |
| **Threading Model** | Single-threaded execution; multi-threaded I/O (Redis 6+) | Pure multi-threaded (scales across CPU cores natively) |
| **Persistence** | RDB snapshots, AOF command logs, Hybrid | **None** (purely volatile) |
| **High Availability** | Sentinel (automated failover), Cluster (16,384 hash slots) | Client-side consistent hashing only |
| **Eviction Mechanics** | LRU, LFU, TTL, Random (configurable per keyspace) | LRU per slab class (slab fragmentation risk) |
| **Server-Side Logic** | Lua scripting, Redis Functions, Transactions | Simple atomic CAS (Check-and-Set) |

### 4. Why is Redis Fast? (The 4 Pillars)
> **Junior Answer:** "Because data is in RAM."  
> **Senior Answer:**
> 1. **In-Memory Operations:** Pure RAM access eliminates disk seek latency.
> 2. **Non-Blocking Single-Threaded Execution:** Eliminates thread context-switching overhead, CPU cache invalidation, and internal lock contention (no mutexes/latches).
> 3. **Non-Blocking OS I/O Multiplexing:** Uses kernel event queues (`epoll` on Linux, `kqueue` on macOS) to handle tens of thousands of connections on a single thread.
> 4. **Hardware-Engineered C Data Structures:** SDS (Simple Dynamic Strings), listpacks, and skiplists optimized for contiguous CPU cache-line alignment.

### 5. When NOT to Use Redis
* **Cold / Massive Datasets:** Datasets exceeding RAM capacity where cost per GB in memory is prohibitive.
* **Complex Relational Queries:** Ad-hoc joins, multi-table grouping, secondary index querying.
* **Synchronous Zero-Data-Loss Financial Ledgers:** Redis replication is asynchronous by default. Enforcing `appendfsync always` degrades throughput to disk speeds.
* **Large Blob Storage:** Storing 20MB files blocks the single-threaded event loop during serialization and socket transport.

---

# Phase 2: Redis Architecture & Threading Model

### 1. The Request/Response Lifecycle & Latency Breakdown
```
[Client App] ──(1) Serialization──> 
             ──(2) Client Socket Buffer──> 
             ──(3) Network RTT (0.5ms - 2.0ms)──> 
             ──(4) Redis TCP Recv Buffer──> 
             ──(5) Event Loop: Read & Parse RESP──> 
             ──(6) Command Execution in RAM (< 5µs)──> 
             ──(7) Format RESP into Client Output Buffer──> 
             ──(8) Network RTT (0.5ms - 2.0ms)──> 
             ──(9) Client Deserialization──> [Client App]
```
* **Network & Serialization:** Consumes **$95\%$ to $99\%$** of wall-clock latency ($0.5-2.0\text{ms}$).
* **Redis RAM Execution:** Takes **$< 5\mu\text{s}$**.

### 2. Redis 6+ Multi-Threaded I/O vs. Execution
* **Single-Threaded:** Core command execution against in-memory dictionaries remains strictly single-threaded. This preserves lock-free atomicity.
* **Multi-Threaded:** Background POSIX worker threads read command packets off network sockets, parse RESP tokens, and write serialized output buffers back to sockets.

```
Client Sockets ──► [I/O Thread 1] ──► Parse Command ──┐
Client Sockets ──► [I/O Thread 2] ──► Parse Command ──┼──► [MAIN THREAD] 
Client Sockets ──► [I/O Thread 3] ──► Parse Command ──┘    (Executes Commands
                                                            Atomically in RAM)
                                                                 │
Client Sockets ◄── [I/O Thread 1] ◄── Write Sockets ◄────────────┤
Client Sockets ◄── [I/O Thread 2] ◄── Write Sockets ◄────────────┤
Client Sockets ◄── [I/O Thread 3] ◄── Write Sockets ◄────────────┘
```

---

# Phases 3 & 4: CLI Essentials & Production Commands

### 1. Essential Atomic String Primitives
* `SET key value NX EX 30`: Sets key with 30s TTL **if and only if it does not exist** (Distributed lock primitive).
* `SET key value XX`: Sets key **only if it already exists** (Safe cache refresh).
* `GETDEL key`: Atomically reads value and deletes key in 1 RTT (One-time tokens / OTP).
* `GETEX key EX 60`: Atomically reads value and refreshes TTL (Sliding session renewal).

### 2. `KEYS` vs. `SCAN`
```
┌───────────────────┬────────────────────────────────────────┬────────────────────────────────────────┐
│ Dimension         │ KEYS pattern                           │ SCAN cursor [MATCH pattern] [COUNT N]  │
├───────────────────┼────────────────────────────────────────┼────────────────────────────────────────┤
│ Complexity        │ O(N) where N is all keys in database   │ O(1) per step; O(N) across full scan   │
│ Event Loop Impact │ Blocks main thread for seconds         │ Non-blocking; returns batch & cursor   │
│ Production Status │ Strictly Banned (rename-command KEYS "")│ Safe for operational scripts           │
└───────────────────┴────────────────────────────────────────┴────────────────────────────────────────┘
```
* **Reverse-Binary Cursor:** `SCAN` uses reverse-binary iteration ($0 \to 2 \to 1 \to 3$ on 2-bit tables). When Redis doubles or halves its hash table size during dynamic rehashing, this traversal avoids repeating or skipping buckets.

### 3. Production Diagnostic Commands
* `INFO`: Returns internal runtime stats:
  * `INFO memory`: `used_memory`, `used_memory_rss`, `mem_fragmentation_ratio`.
  * `INFO clients`: `connected_clients`, `blocked_clients`, `client_recent_max_output_buffer`.
  * `INFO stats`: `total_connections_received`, `rejected_connections`, `evicted_keys`.
  * `INFO replication`: `role`, `connected_slaves`, `repl_backlog_active`.
* `SLOWLOG GET 10`: Queries commands exceeding `slowlog-log-slower-than` (default 10,000µs).
* `MEMORY USAGE <key>`: Returns exact byte allocation (data + internal metadata) for a key.
* `CLIENT LIST`: Lists every active connection, IP, idle time, and pending output buffer bytes.
* `CLIENT KILL [ID id | ADDR ip:port]`: Terminates runaway or leaked connections.

---

# Phase 5: Data Types & Internal Encodings

### 1. The `redisObject` (`robj`) Structure
Every Redis key maps to a 16-byte metadata header before data is stored:
```c
struct redisObject {
    unsigned type:4;       // REDIS_STRING, REDIS_LIST, etc.
    unsigned encoding:4;   // RAW, EMBSTR, INT, LISTPACK, SKIPLIST, etc.
    unsigned lru:24;      // LRU access time or LFU frequency counter
    int refcount;          // Reference count (memory reclamation)
    void *ptr;             // 64-bit pointer to actual underlying value
};
```

### 2. Core Data Structures Deep Dive
```
┌──────────────┬────────────────────────┬─────────────┬───────────────────────────────────────┐
│ Data Type    │ Internal Encodings     │ Time Comp.  │ SDE-2 Internal Mechanism              │
├──────────────┼────────────────────────┼─────────────┼───────────────────────────────────────┤
│ STRING       │ INT, EMBSTR, RAW       │ O(1)        │ Simple Dynamic String (SDS)           │
├──────────────┼────────────────────────┼─────────────┼───────────────────────────────────────┤
│ LIST         │ QUICKLIST (Listpacks)  │ Head/Tail:  │ Linked list of continuous listpack    │
│              │                        │ O(1); Mid:  │ memory chunks (cache locality)        │
│              │                        │ O(N)        │                                       │
├──────────────┼────────────────────────┼─────────────┼───────────────────────────────────────┤
│ HASH         │ LISTPACK -> HASHTABLE  │ O(1) field  │ Compact array if small; dual-table    │
│              │                        │ lookup      │ incremental rehashing if large        │
├──────────────┼────────────────────────┼─────────────┼───────────────────────────────────────┤
│ SET          │ INTSET -> HASHTABLE    │ O(1)        │ Sorted C array if integers;           │
│              │                        │ membership  │ Dict with NULL values if large/strings│
├──────────────┼────────────────────────┼─────────────┼───────────────────────────────────────┤
│ SORTED SET   │ LISTPACK -> SKIPLIST + │ O(log N)    │ Dual-structure: Skip List (ranges)    │
│ (ZSET)       │ HASHTABLE              │ insertion   │ + Hash Table (O(1) score lookup)      │
└──────────────┴────────────────────────┴─────────────┴───────────────────────────────────────┘
```

* **Simple Dynamic String (SDS):** Stores length explicitly ($O(1)$ `strlen`), is binary safe (supports embedded `\0` bytes), and pre-allocates buffer space to eliminate repeated `malloc` calls.
* **`HEXPIRE` (Redis 7.4+):** Enables TTL expiration on **individual fields** inside a Hash:
  ```text
  HEXPIRE user:100 300 FIELDS 2 session_token temp_otp
  ```
* **Sorted Set Dual Structure:**
  1. `dict`: Maps `member -> score` in $O(1)$ time.
  2. `zskiplist`: Multi-level probabilistic skip list maintaining elements sorted by score. Range queries (`ZRANGEBYSCORE`) locate start node in $O(\log N)$ and walk the level-1 forward pointers.

### 3. Specialized Data Types
* **BITMAP:** Strings accessed at bit-level offsets ($2^{32}-1$ bits max). Perfect for Daily Active Users (DAU): 100M users = $11.9\text{ MB}$ RAM.
* **HYPERLOGLOG:** Probabilistic cardinality counting based on Flajolet-Martin algorithm. Uses a deterministic **12 KB fixed memory footprint** with a standard error rate of $\approx \mathbf{0.81\%}$ (`PFADD`, `PFCOUNT`, `PFMERGE`).
* **GEOSPATIAL:** Stored inside a Sorted Set. Interleaves latitude and longitude into a **52-bit Geohash integer score**. Proximity queries (`GEOSEARCH`) execute as range scans over the 1D sorted score index.
* **STREAMS:** Append-only log of Radix Trees containing listpacks. Features Consumer Groups, message offsets, and a **Pending Entries List (PEL)** for crash recovery.

---

# Phase 6: TTL & Expiration Mechanics

### 1. Passive vs. Active Expiration
* **Passive (Lazy):** When a client accesses a key (`GET`, `HGET`), Redis checks its TTL timestamp. If expired, Redis deletes the key, synthesizes a `DEL`, and returns `(nil)`.
* **Active (Periodic):** Every 100ms (10Hz), `serverCron` samples 20 random keys with TTLs. If $>25\%$ are expired, Redis loops immediately up to a $25\text{ms}$ CPU limit.

### 2. The Expiration Cascade Disaster
If 1,000,000 keys expire at the exact same second:
* Active expiration loops repeatedly, consuming its max CPU time slice every cycle.
* Normal user commands experience head-of-line blocking and latency spikes.
* **Mitigation (TTL Jitter):**
  $$\text{TTL} = \text{BaseTTL} + \text{Random}(0, \text{JitterSeconds})$$

### 3. Expiration in Distributed Setups
* **Replicas do NOT expire keys independently.**
* The Primary generates a synthetic `DEL` command upon expiration and streams it to replicas.

---

# Phase 7: Memory Management & Eviction Policies

### 1. The 8 Eviction Policies (`maxmemory-policy`)
```
┌─────────────────┬──────────┬────────────────────────────────────────────────────────┐
│ Policy          │ Scope    │ Mechanics & Interview Best Use Case                    │
├─────────────────┼──────────┼────────────────────────────────────────────────────────┤
│ noeviction      │ All Keys │ Returns OOM error on writes. Reads still work. Default. │
│ (Default)       │          │ Mandatory when Redis is used as a primary database.   │
├─────────────────┼──────────┼────────────────────────────────────────────────────────┤
│ allkeys-lru     │ All Keys │ Evicts Least Recently Used keys across entire keyspace.│
│                 │          │ Standard choice for a general-purpose caching layer.   │
├─────────────────┼──────────┼────────────────────────────────────────────────────────┤
│ volatile-lru    │ TTL Only │ Evicts Least Recently Used keys ONLY among keys with   │
│                 │          │ an expiration set. Keeps permanent keys safe.          │
├─────────────────┼──────────┼────────────────────────────────────────────────────────┤
│ allkeys-lfu     │ All Keys │ Evicts Least Frequently Used keys (frequency-based).   │
│                 │          │ Prevents cache pollution from rare burst scans.        │
├─────────────────┼──────────┼────────────────────────────────────────────────────────┤
│ volatile-lfu    │ TTL Only │ Evicts Least Frequently Used keys ONLY among TTL keys. │
├─────────────────┼──────────┼────────────────────────────────────────────────────────┤
│ volatile-ttl    │ TTL Only │ Evicts keys with the shortest remaining TTL first.     │
├─────────────────┼──────────┼────────────────────────────────────────────────────────┤
│ allkeys-random  │ All Keys │ Randomly drops keys to free space. (Rarely used).       │
├─────────────────┼──────────┼────────────────────────────────────────────────────────┤
│ volatile-random │ TTL Only │ Randomly drops keys with an expiration set.            │
└─────────────────┴──────────┴────────────────────────────────────────────────────────┘
```

### 2. Approximated LRU
* True LRU requires 16 bytes of pointer overhead per key and locks/updates pointers on every read.
* Redis evaluates a 24-bit `lru` timestamp stored in the `redisObject` across a random sample of $N$ keys (default $N=5$). At $N=10$, accuracy matches true LRU with zero pointer memory overhead.

### 3. Memory Fragmentation
$$\text{mem\_fragmentation\_ratio} = \frac{\text{used\_memory\_rss}}{\text{used\_memory}}$$
* If ratio $> 1.5$: OS holds physical pages that Jemalloc freed due to power-of-2 allocation chunking.
* **Fix:** `CONFIG SET activedefrag yes`.

### 4. Big Keys vs. Hot Keys
* **Big Key:** High memory size. Detected via `redis-cli --bigkeys`. Cleaned up using **`UNLINK`** (never `DEL`).
* **Hot Key:** High QPS on a single key. Detected via `redis-cli --hotkeys` (requires LFU policy). Solved via client-side caching (Caffeine) or key replication (`hotkey:1`, `hotkey:2`).

---

# Phase 8: Atomicity, Transactions & Concurrency

### 1. Command Atomicity vs. `MULTI`/`EXEC`
* Individual commands are natively atomic.
* `MULTI`/`EXEC` queues commands into a memory buffer and executes them sequentially without interleaving commands from other clients.

### 2. Why Redis Transactions Have No Rollback
```text
MULTI
SET user:100 "Alice"
INCR user:100             <-- Fails at runtime (WRONGTYPE)
SET email "a@b.com"
EXEC
--> user:100 is "Alice", INCR fails, email is STILL successfully set to "a@b.com".
```
* Redis does not support rollback. antirez designed this because runtime errors are developer bugs (type mismatches), not hardware/constraint conflicts. Avoiding undo logs preserves performance.

### 3. Optimistic Locking with `WATCH`
```text
WATCH account:100
val = GET account:100
MULTI
SET account:100 (val - 10)
EXEC
```
* If another client modifies `account:100` before `EXEC`, the transaction aborts and returns `(nil)`. The client retries in a loop.

---

# Phase 9: Redis as a Distributed Cache

### 1. Cache Patterns Matrix
* **Cache-Aside (Lazy Loading):** App queries Cache. On miss: queries DB, populates Cache. On write: updates DB, evicts Cache.
* **Read-Through / Write-Through:** App talks only to Cache provider; Cache handles DB reads/writes synchronously.
* **Write-Behind (Write-Back):** App writes to Cache; Cache asynchronously flushes batch writes to DB. Extreme write throughput, but risks data loss on cache crash.

### 2. The Invalidation Race & Delayed Double Deletion
* **Rule:** Update Database FIRST, then Evict (Delete) Cache.
* **Replication Lag Race:** If a lagging read replica returns stale data to another thread during cache repopulation:
  * **Solution (Delayed Double Deletion):** Evict cache immediately on write, then publish a delayed event (via SQS/Kafka with 1s delay) to evict the cache key a second time.

### 3. The 4 Classic Cache Disasters
```
┌───────────────────────────┬───────────────────────────────────────┬─────────────────────────────────────────┐
│ Disaster                  │ Root Cause                            │ Production Mitigation Strategy          │
├───────────────────────────┼───────────────────────────────────────┼─────────────────────────────────────────┤
│ 1. Cache Stampede         │ A hot key with millions of reads      │ 1. Mutex lock on cache miss (only 1     │
│ (Thundering Herd)         │ expires. All requests miss and hammer │    thread queries DB; others wait).     │
│                           │ the DB at the exact same millisecond. │ 2. Probabilistic early recomputation    │
│                           │                                       │    (XFetch algorithm).                  │
├───────────────────────────┼───────────────────────────────────────┼─────────────────────────────────────────┤
│ 2. Cache Avalanche        │ Massive numbers of keys expire at the │ 1. TTL Jitter: Add random offset        │
│                           │ same time, OR the Redis node crashes. │    (e.g., TTL = 3600s + rand(0, 300s)). │
│                           │ DB is crushed by cascading misses.    │ 2. High-Availability (Cluster/Sentinel).│
│                           │                                       │ 3. Circuit breaker (Resilience4j).      │
├───────────────────────────┼───────────────────────────────────────┼─────────────────────────────────────────┤
│ 3. Cache Penetration      │ Malicious/buggy requests query IDs    │ 1. Negative Caching: Cache null values  │
│                           │ that DO NOT exist in DB or Cache.     │    with a short TTL (e.g., 60s).        │
│                           │ Every request bypasses cache to DB.   │ 2. Bloom Filter in front of cache.      │
├───────────────────────────┼───────────────────────────────────────┼─────────────────────────────────────────┤
│ 4. Cache Breakdown        │ Extreme traffic on a single hot key   │ Local in-memory caching (Caffeine) in   │
│ (Hot Key)                 │ saturates the network bandwidth of    │ the Java app, or key replication across │
│                           │ the single Redis shard holding it.    │ shards (hotkey:1, hotkey:2, etc.).      │
└───────────────────────────┴───────────────────────────────────────┴─────────────────────────────────────────┘
```

---

# Phase 10: Redis + Spring Boot & Drivers

### 1. Lettuce vs. Jedis
* **Jedis:** Blocking, thread-unsafe. Requires 1 TCP connection per thread (`JedisPool`). 500 threads = 500 open TCP connections.
* **Lettuce (Spring Default):** Built on Netty (asynchronous, non-blocking, thread-safe). A single shared connection handles hundreds of threads via Netty channel multiplexing.
* **When to Pool Lettuce:** Only for blocking commands (`BLPOP`), transactions (`MULTI`/`EXEC`), or Pub/Sub.

### 2. Serializer Selection
* **Anti-Pattern:** Default `JdkSerializationRedisSerializer` prepends binary headers (`\xac\xed...`), is unreadable in CLI, breaks cross-language compatibility, and creates security risks.
* **Production Standard:**
  ```java
  template.setKeySerializer(new StringRedisSerializer());
  template.setValueSerializer(new GenericJackson2JsonRedisSerializer());
  ```

---

# Phase 11: Redis Persistence

### 1. RDB & Linux Copy-on-Write (COW)
* `BGSAVE` calls `fork()`. Linux clones the parent process's **Page Table** (not physical RAM).
* When writes occur, CPU triggers Page Faults; Linux clones individual 4KB memory pages.
* **Risk:** If write throughput is heavy during `BGSAVE`, cloned pages can surge RAM usage by $50-100\%$, triggering the Linux OOM killer (`SIGKILL 137`).
* **Sizing Rule:** Set `maxmemory` to $\le 60\%$ of host RAM if snapshotting on Primary, or run snapshots only on dedicated Read Replicas.

### 2. AOF `appendfsync` Modes
* `always`: Fsync on every write (RPO $\approx 0$, throughput collapses to $\approx 2\text{k}$ QPS).
* `everysec`: Background thread fsyncs at 1Hz (RPO $\le 1-2\text{s}$, throughput $\approx 100\text{k}$ QPS). **Production standard.**
* `no`: Leaves flushing to OS buffer cache (RPO up to 30s).

### 3. Hybrid Persistence (`aof-use-rdb-preamble yes`)
* AOF rewrite writes current state as an **RDB binary header**, followed by an **incremental text AOF tail**.
* Delivers fast reboot recovery (RDB deserialization) + low data loss (AOF 1s window).

---

# Phase 12: High Availability (Replication & Sentinel)

### 1. Replication Internals
* Asynchronous stream propagation: Master acknowledges writes to client immediately, streams bytes to replicas.
* **Replication Backlog Ring Buffer (`repl-backlog-size`):** If a replica reconnects within this buffer's offset range, it executes an efficient partial sync (`PSYNC`). If disconnected too long, master must execute an expensive full sync (forking RDB).

### 2. Sentinel Failover State Machine
```
[PING timeout] ──► SDOWN (Subjective Down)
                         │
                         ▼ (Ask peer Sentinels: is-master-down-by-addr)
                   ODOWN (Objective Down, reached quorum)
                         │
                         ▼ (Raft-like consensus among Sentinels)
                   Elect Leader Sentinel (Requires strict majority: N/2 + 1)
                         │
                         ▼ (Select best replica: priority -> offset -> runid)
                   Promote Replica to Master (REPLICAOF NO ONE)
```

### 3. Split-Brain Mitigation
If network partition isolates an old master in a minority partition:
```text
min-replicas-to-write 1
min-replicas-max-lag 10
```
* Master stops accepting writes if it cannot reach at least 1 replica within 10 seconds, preventing phantom write accumulation.

---

# Phase 13: Redis Cluster (Horizontal Sharding)

### 1. The 16,384 Hash Slot Formula
$$\text{Slot} = \text{CRC16}(\text{key}) \pmod{16384}$$
* Why 16,384 ($2^{14}$) instead of 65,536? At 16,384 slots, the heartbeat gossip bitmap is **2 KB** ($16384 / 8$ bits), minimizing network packet overhead.

### 2. Redirection: `MOVED` vs. `ASK`
* **`MOVED <slot> <ip:port>`:** Permanent redirection. Slot migration complete. Smart client updates its local slot cache.
* **`ASK <slot> <ip:port>`:** Ephemeral redirection during active slot migration. Client sends `ASKING` then queries new node; does NOT update local slot cache.

### 3. Hash Tags `{...}` & `cluster-require-full-coverage`
* Keys with `{...}` hash only the enclosed string: `{user:100}:cart` and `{user:100}:orders` land on the **exact same shard**, avoiding `CROSSSLOT` errors.
* **Config:** Set `cluster-require-full-coverage no` so an outage in one slot range does not shut down the entire cluster.

---

# Phase 14: Distributed Locks & Redlock

### 1. The Production Single-Instance Pattern
```java
// 1. Acquire
SET lock:resource:id <unique_uuid_token> NX PX 10000

// 2. Safe Release (Lua Script)
if redis.call("get", KEYS[1]) == ARGV[1] then
    return redis.call("del", KEYS[1])
else
    return 0
end
```
* Deleting without checking the token causes a thread that woke up from a long GC pause to delete a newly acquired lock belonging to another thread!

### 2. Martin Kleppmann's Redlock Critique
1. **Asynchronous Pauses:** Stop-the-world GC or page faults can pause a client while its lock expires in Redis. When it wakes up, it issues corrupting writes.
2. **Clock Drift:** Physical clock jumps (NTP sync) break TTL assumptions.
3. **Fencing Tokens:** Safe locking requires the downstream storage layer to validate monotonically increasing tokens. If the storage layer has fencing tokens, Redlock was unnecessary.
* **Verdict:** Use Redis distributed locks for efficiency/dedup. Use relational DB ACID locks or consensus engines (ZooKeeper/etcd) for financial state.

---

# Phases 15 & 16: Messaging (Pub/Sub vs. Streams)

### 1. Pub/Sub Limitations
* Zero persistence (unconnected subscribers lose messages permanently).
* No message replay or offsets.
* Slow consumers cause client output buffer overflow, forcing Redis to drop the connection.
* **Use case:** Ephemeral cache invalidation broadcast.

### 2. Redis Streams Architecture
* Append-only log with Consumer Groups and Pending Entries List (PEL).
* Recover stuck messages after worker crash:
  ```text
  XPENDING orders group1 - + 10
  XCLAIM orders group1 worker2 3600000 <msg_id>
  ```
* Approximate trimming prevents memory leaks: `XADD stream MAXLEN ~ 100000 * ...`

---

# Phase 17: Pipelining & Performance

### 1. Network RTT Latency Economics
* 4 sequential GETs in an AWS VPC ($1\text{ms}$ RTT): $4 \times 1.0\text{ms} = 4.0\text{ms}$ (Redis CPU active for $8\mu\text{s}$).
* 4 pipelined GETs in 1 batch: $1 \times 1.0\text{ms} = 1.0\text{ms}$ ($4\times$ speedup).
* **`MGET` vs Pipeline:** `MGET` is a single atomic command. Pipelined commands can have other client commands interleave between them on the main thread.

### 2. Client-Side Caching (RESP3 Tracking)
* Client caches hot keys in JVM memory (Caffeine).
* Redis tracks client keys (`CLIENT TRACKING on`) and pushes invalidation messages when mutated, achieving **$0\text{ms}$ local reads**.

---

# Phase 18: Lua Scripting & Redis Functions

### 1. Server-Side Atomicity
* Lua executes atomically on the single main thread in **1 network round-trip**.
* Pre-load scripts via `SCRIPT LOAD` and execute using `EVALSHA <sha1>` to conserve network bandwidth.
* **Redis Functions (7.0+):** Stored inside the database, persisted in RDB/AOF, and replicated natively.

### 2. Token Bucket Rate Limiter Script
```lua
local data = redis.call('HMGET', KEYS[1], 'tokens', 'last_refreshed')
local tokens = tonumber(data[1]) or capacity
local last_refreshed = tonumber(data[2]) or now

local elapsed = math.max(0, now - last_refreshed)
tokens = math.min(capacity, tokens + (elapsed / 1000) * refill_rate)

if tokens >= requested then
    tokens = tokens - requested
    redis.call('HMSET', KEYS[1], 'tokens', tokens, 'last_refreshed', now)
    redis.call('EXPIRE', KEYS[1], ttl)
    return 1 -- ALLOWED
else
    return 0 -- REJECTED (HTTP 429)
end
```

---

# Phases 19, 20, 21, & 21b: Operations, Security & AWS Cloud

### 1. Incident Triage Runbook
* **High Latency:** Run `SLOWLOG GET 10`. Look for $O(N)$ commands (`KEYS`, `SMEMBERS`, `HGETALL`). Never run `MONITOR`.
* **High Memory (95%):** Run `INFO memory` $\to$ `redis-cli --bigkeys`. Reclaim large keys using `UNLINK` (never `DEL`). If fragmentation $> 1.5$, run `CONFIG SET activedefrag yes`.
* **Connection Exhaustion:** Run `CLIENT LIST`. Inspect `idle` vs `age` to locate connection leaks in microservice pools.

### 2. Capacity Sizing Formula
$$\text{Total RAM} = \text{Key Count} \times (\text{Key Size} + \text{Value Size} + 56\text{B Overhead}) \times 1.4\text{ (Buffer)} \times \text{Replication Multiplier}$$

### 3. AWS ElastiCache vs. Amazon MemoryDB
* **ElastiCache:** In-memory caching layer. Replicates asynchronously ($<1\text{ms}$ latency). RPO $> 0$ on failover.
* **MemoryDB:** Primary transactional database. Writes synchronously to a durable Multi-AZ Transaction Log before acknowledging. Guarantees **RPO = 0 (Zero Data Loss)** with $2-4\text{ms}$ write latency.

---

# Phase 22: The 18 Production System Designs

```
┌────┬─────────────────────────────┬───────────────────┬──────────────────────────────────────────┐
│ #  │ System Design Target        │ Primary Structure │ Core SDE-2 Architecture Pattern          │
├────┼─────────────────────────────┼───────────────────┼──────────────────────────────────────────┤
│ 1  │ Distributed Cache           │ STRING            │ Cache-Aside + Stampede Mutex + CDC Inval │
│ 2  │ API Gateway Rate Limiter    │ HASH (Token Bucket│ Local Gateway Token Batching (0ms latency│
│ 3  │ Distributed Lock            │ STRING            │ SET NX PX + UUID Token + Lua Release     │
│ 4  │ Real-Time Leaderboard       │ SORTED SET (ZSET) │ Kafka Ingestion Decoupling + Read Replica│
│ 5  │ Session Management Store    │ STRING / HASH     │ Sliding TTL renewal via GETEX            │
│ 6  │ Notification Broker         │ PUB/SUB & STREAMS │ Ephemeral presence (Pub/Sub) + Push Log  │
│ 7  │ Distributed Job Queue       │ STREAMS           │ Consumer Groups + PEL + XCLAIM crash rec │
│ 8  │ High-Scale URL Shortener    │ STRING            │ Base62 counter (INCRBY) + Cache-Aside    │
│ 9  │ Flash Sale Engine           │ STRING & SET      │ Atomic Lua reservation (Zero DB traffic) │
│ 10 │ Inventory Reservation       │ STRING            │ Atomic DECRBY + Delayed SQS 15m Rollback │
│ 11 │ Ticket Booking Platform     │ SET & HASH        │ Pre-indexed seat availability sets (SPOP)│
│ 12 │ Nearby Driver Search (Uber) │ GEOSPATIAL (ZSET) │ 52-bit Geohash range scan (GEOSEARCH)    │
│ 13 │ Real-Time Counter Service   │ STRING (HyperLog) │ HyperLogLog (12KB fixed) for UV counting │
│ 14 │ Idempotency Service         │ STRING            │ SET NX EX ("IN_PROGRESS") -> XX (Payload)│
│ 15 │ Distributed Deduplication   │ BITMAP / SET      │ Bitwise offset checks for 100M user DAU  │
│ 16 │ Social Timeline Fan-Out     │ LIST / ZSET       │ Push normal users (LPUSH+LTRIM) / Pull ce│
│ 17 │ API Gateway Caching Layer   │ STRING            │ RESP3 Client-Side Tracking (0ms hop)     │
│ 18 │ E-commerce Cart Store       │ HASH              │ Hash per user cart:{user_id}             │
└────┴─────────────────────────────┴───────────────────┴──────────────────────────────────────────┘
```

---

# Technology Matrix: Redis vs. Other Systems

```
┌─────────────┬─────────────────────┬──────────────────────┬──────────────────────┬───────────────────────────┐
│ System      │ Primary Storage     │ Durability           │ Typical Latency      │ Best Interview Use Case   │
├─────────────┼─────────────────────┼──────────────────────┼──────────────────────┼───────────────────────────┤
│ Redis       │ In-Memory RAM       │ Async RDB/AOF        │ Sub-millisecond      │ Caching, ephemeral state, │
│             │                     │ (RPO > 0)            │ (< 1ms)              │ rate limiting, locks      │
├─────────────┼─────────────────────┼──────────────────────┼──────────────────────┼───────────────────────────┤
│ PostgreSQL  │ Disk B-Tree / WAL   │ Full ACID (Sync WAL) │ Single-digit ms      │ Relational source of      │
│             │                     │ (RPO = 0)            │ (2 - 10ms)           │ truth, joins, financial   │
├─────────────┼─────────────────────┼──────────────────────┼──────────────────────┼───────────────────────────┤
│ MongoDB     │ Disk WiredTiger     │ Configurable Write   │ Low single-digit ms  │ Dynamic schema JSON       │
│             │ B-Tree              │ Concern (majority)   │ (2 - 5ms)            │ document storage          │
├─────────────┼─────────────────────┼──────────────────────┼──────────────────────┼───────────────────────────┤
│ Memcached   │ In-Memory RAM       │ None (Volatile)      │ Sub-millisecond      │ Pure multithreaded key-val│
│             │ Slab Allocator      │                      │ (< 1ms)              │ cache without structures  │
├─────────────┼─────────────────────┼──────────────────────┼──────────────────────┼───────────────────────────┤
│ Kafka       │ Sequential NVMe     │ Distributed Commit   │ Low ms (Pipelined)   │ Long-term event replay,   │
│             │ Tiered Disk / S3    │ Log (High Durability)│ (2 - 10ms)           │ massive event streaming   │
├─────────────┼─────────────────────┼──────────────────────┼──────────────────────┼───────────────────────────┤
│ DynamoDB    │ SSD Partition Hash  │ Multi-AZ Sync Log    │ Single-digit ms      │ Serverless key-value,     │
│             │ B-Tree              │ (RPO = 0)            │ (4 - 8ms)            │ petabyte auto-scaling     │
└─────────────┴─────────────────────┴──────────────────────┴──────────────────────┴───────────────────────────┘
```

---

# The Final Capstone Assessment & Solutions

### Core Diagnostic Solutions
* **100% CPU Saturation:** Inspect `SLOWLOG GET 10`. Look for $O(N)$ operations (`KEYS *`, `HGETALL`). Never run `MONITOR`.
* **Exit Code 137 OOM Crash:** Linux Copy-on-Write page fault cloning during `BGSAVE`. Size `maxmemory` $\le 60\%$ of host RAM, or offload snapshots to read replicas.
* **Sentinel Failover Freeze:** With 2 Sentinels, quorum of 2 requires strict majority ($2/2 + 1 = 2$). If 1 AZ dies, consensus is impossible. Always deploy $\ge 3$ Sentinels across 3 AZs.
* **Unsafe Distributed Lock:** Releasing with `DEL` deletes another thread's newly acquired lock after a GC pause. Always release with atomic Lua checking the unique UUID token.

---

### Master Review Framework for Senior Interviews
Whenever an interviewer presents a Redis architectural challenge, follow this structural format:
$$\textbf{Direct Definition} \longrightarrow \textbf{Why} \longrightarrow \textbf{Internal C Mechanism} \longrightarrow \textbf{Failure Modes} \longrightarrow \textbf{Production Trade-offs}$$
