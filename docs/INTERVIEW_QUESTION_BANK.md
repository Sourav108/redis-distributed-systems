# SDE-2 & Senior Backend Engineer: Redis Master Interview Question Bank
### 100+ Real Interview Questions, Senior Model Answers, Failure Modes & Trap Explanations

---

## Table of Contents
1. [Core Architecture & Threading Model](#1-core-architecture--threading-model)
2. [Data Structures, Encodings & Memory Internals](#2-data-structures-encodings--memory-internals)
3. [TTL, Expiration & Eviction Mechanics](#3-ttl-expiration--eviction-mechanics)
4. [Persistence, Copy-on-Write & Durability](#4-persistence-copy-on-write--durability)
5. [Replication, Sentinel & High Availability](#5-replication-sentinel--high-availability)
6. [Redis Cluster, Sharding & Hash Slots](#6-redis-cluster-sharding--hash-slots)
7. [Distributed Locks, Redlock & Concurrency](#7-distributed-locks-redlock--concurrency)
8. [Messaging: Pub/Sub vs. Streams vs. Kafka vs. RabbitMQ](#8-messaging-pubsub-vs-streams-vs-kafka-vs-rabbitmq)
9. [Performance, Pipelining & Client-Side Caching](#9-performance-pipelining--client-side-caching)
10. [AWS Cloud: ElastiCache vs. Amazon MemoryDB](#10-aws-cloud-elasticache-vs-amazon-memorydb)
11. [Production Incident Triage & Live Runbooks](#11-production-incident-triage--live-runbooks)
12. [Senior Bar-Raiser Traps & Counter-Intuitive Scenarios](#12-senior-bar-raiser-traps--counter-intuitive-scenarios)

---

# 1. Core Architecture & Threading Model

### Q1.1: Why is "Redis is fast because it runs in RAM" an incomplete interview answer?
**Model SDE-2 Answer:**
> "Storing data in RAM only explains the low baseline latency of memory access (~100ns vs ~100µs on NVMe SSD). If you place MySQL or PostgreSQL on a RAM disk (`tmpfs`), it still will not achieve Redis throughput (>100k QPS per core). 
> Redis's speed relies on four distinct architectural pillars:
> 1. **Pure In-Memory Storage:** Eliminates disk seek penalties and buffer pool translation layers.
> 2. **Single-Threaded Non-Blocking Command Execution:** Eliminates OS thread context-switching overhead, CPU cache thrashing, and internal lock contention (no mutexes, semaphores, or read-write locks around data structures).
> 3. **Non-Blocking OS I/O Multiplexing:** Utilizes kernel event loops (`epoll` on Linux, `kqueue` on macOS) to monitor tens of thousands of open sockets on a single thread.
> 4. **Hardware-Engineered C Data Structures:** Custom implementations (Simple Dynamic Strings, quicklists, listpacks, skiplists) tailored for contiguous CPU cache-line alignment (L1/L2 cache locality)."

---

### Q1.2: Is Redis single-threaded or multi-threaded? Explain Redis 6+ precisely.
**Model SDE-2 Answer:**
> "Command execution against in-memory data structures is **strictly single-threaded**. This guarantees that all operations are natively atomic without locks.
> However, since **Redis 6.0**, Redis offloads **network socket I/O** to background worker threads:
> * **Threaded tasks:** Reading raw network packets off client TCP sockets, parsing the RESP command buffer, and serializing/writing output buffers back to client sockets.
> * **Main thread task:** Taking parsed commands, executing them sequentially against the keyspace, and placing responses into output buffers.
> This offloading delivers a 2x to 2.5x throughput gain on multi-core machines because socket I/O and TLS encryption consume up to 50% of CPU cycles at scale."

---

### Q1.3: Where does latency actually originate in a typical microservice Redis call?
**Model SDE-2 Answer:**
> "In a healthy AWS VPC setup, **95% to 99%** of wall-clock latency originates in the **Client and Network hops**, not inside Redis.
> * Client Serialization & Deserialization: ~50µs - 200µs
> * Client Socket Buffer to NIC: ~20µs
> * Network Round-Trip Time (RTT): **0.5ms - 1.5ms**
> * Redis Command Execution in RAM: **< 5µs** (for O(1) lookups)
> Therefore, architectural optimizations like **pipelining**, **batching (MGET)**, and **RESP3 client-side caching** yield far greater latency reductions than micro-optimizing Redis commands."

---

# 2. Data Structures, Encodings & Memory Internals

### Q2.1: What is the internal memory overhead of a Redis key before any data is stored?
**Model SDE-2 Answer:**
> "Every key-value pair points to a 16-byte C struct called `redisObject` (`robj`):
> * `type (4 bits)`: Data type (string, list, set, zset, hash).
> * `encoding (4 bits)`: Internal representation (raw, embstr, int, listpack, skiplist).
> * `lru/lfu (24 bits)`: Timestamp or frequency counter for eviction.
> * `refcount (32 bits)`: Reference count for memory management.
> * `*ptr (64 bits)`: 8-byte pointer to the actual heap memory allocation.
> Including the dictionary entry (`dictEntry`) in the hash table (24 bytes) and allocator (Jemalloc) chunk padding, the metadata overhead is approximately **48 to 56 bytes per key** before storing data."

---

### Q2.2: What is the difference between `EMBSTR` and `RAW` string encodings?
**Model SDE-2 Answer:**
> "Both represent Simple Dynamic Strings (SDS), but differ in memory allocation:
> * **`EMBSTR` (Embedded String):** Used for strings $\le 44\text{ bytes}$. Redis allocates the 16-byte `redisObject` header and the SDS struct together in a **single contiguous 64-byte memory chunk**. This fits into a single CPU L1 cache line ($64\text{ bytes}$), reducing allocation overhead and maximizing CPU cache locality.
> * **`RAW`:** Used for strings $> 44\text{ bytes}$. Redis issues **two separate `malloc` calls**: one for the `redisObject` and one for the SDS buffer.
> * *Interview Gotcha:* `EMBSTR` is immutable; appending to an `EMBSTR` string automatically converts it into a `RAW` string."

---

### Q2.3: Why does a Redis Sorted Set (ZSET) use both a Skip List and a Hash Table?
**Model SDE-2 Answer:**
> "A Sorted Set maintains **two data structures simultaneously** to provide optimal time complexity for both point and range queries:
> 1. **Hash Table (`dict`):** Maps `member -> score`. Provides **$O(1)$** complexity for score lookups (`ZSCORE`) and existence checks.
> 2. **Skip List (`zskiplist`):** Maintains members ordered by score. Provides **$O(\log N)$** insertion, deletion, and range queries (`ZRANGEBYSCORE`, `ZREVRANK`).
> 
> *Why a Skip List over a Red-Black / AVL Tree?*
> Range scans are trivial: you locate the start node in $O(\log N)$ and simply walk the level-1 forward linked list pointers. Skip lists also consume less memory overhead per node and require zero complex tree rebalancing rotations during concurrent updates."

---

### Q2.4: What is `HEXPIRE` in Redis 7.4+, and what real-world problem does it solve?
**Model SDE-2 Answer:**
> "Historically, Redis only supported TTL at the **key level**. If you cached a user profile Hash (`user:100`), you could only expire the entire user profile.
> **`HEXPIRE` (Redis 7.4+)** enables setting TTLs on **individual fields inside a single Hash**:
> ```text
> HEXPIRE user:100 300 FIELDS 2 session_token temp_otp
> ```
> This solves the multi-entity cache dilemma: previously, developers either created hundreds of individual String keys (multiplying key metadata overhead by 56 bytes per key) or serialized complex JSON payloads with custom application-level expiration timestamps. `HEXPIRE` combines the memory efficiency of Hashes with field-level TTL lifecycle management."

---

### Q2.5: What is the risk of using Bitmaps for sparse user IDs?
**Model SDE-2 Answer:**
> "A Redis Bitmap is an ordinary String accessed at bit offsets (up to $2^{32}-1$).
> If you have a user with ID `2,000,000,000` and execute:
> ```text
> SETBIT user:logins 2000000000 1
> ```
> Redis allocates the **entire contiguous memory space up to that bit offset immediately** ($\approx 250\text{ MB of RAM}$), filled with zeros. On the single-threaded event loop, allocating 250MB causes a severe latency spike. Bitmaps should only be used when user IDs are densely packed positive integers."

---

# 3. TTL, Expiration & Eviction Mechanics

### Q3.1: Does Redis delete an expired key immediately when its TTL reaches zero?
**Model SDE-2 Answer:**
> "No. Redis does **not** attach an OS timer per key. Real-time deletion of millions of individual keys would overwhelm the single thread.
> Redis deletes expired keys using a **Dual Expiration Engine**:
> 1. **Passive (Lazy) Expiration:** When a client accesses a key (`GET`, `HGET`), Redis checks its TTL timestamp. If expired, Redis deletes the key, synthesizes a `DEL` command, and returns `(nil)`.
> 2. **Active (Periodic) Expiration:** Ten times per second (10Hz) in `serverCron`, Redis samples **20 random keys with TTLs**. It deletes all expired keys found. If **more than 25%** (5 of 20) are expired, it repeats the loop immediately, up to a safety CPU brake of $25\text{ms}$."

---

### Q3.2: What is an Expiration Cascade, and how do you prevent it?
**Model SDE-2 Answer:**
> "If an application sets 1,000,000 keys with the exact same TTL (e.g., `EXPIRE 3600` at midnight):
> * When the hour arrives, the active expiration loop continuously hits $>25\%$ expired keys in its 20-key samples.
> * It exhausts its max $25\text{ms}$ CPU time slice every cycle, causing head-of-line blocking on the main thread and spiking API latencies.
> * **Mitigation (TTL Jitter):** Always add random entropy to cache expiration:
>   $$\text{TTL} = \text{BaseTTL} + \text{Random}(0, \text{JitterSeconds})$$
>   Spreading 1M keys over a 5-minute band eliminates expiration spikes entirely."

---

### Q3.3: Contrast Eviction vs. Expiration. What happens under `noeviction`?
**Model SDE-2 Answer:**
> "* **Expiration:** Time-based cleanup (TTL reaching zero).
> * **Eviction:** Memory-based cleanup, triggered **only when `used_memory >= maxmemory`**.
> * Under **`noeviction`** (the default policy): When RAM hits `maxmemory`, all incoming **write commands** (`SET`, `HSET`, `LPUSH`) fail with an `OOM command not allowed when used memory > 'maxmemory'` error. **Read commands (`GET`, `HGET`) continue to succeed normally**."

---

### Q3.4: How does Approximated LRU work, and why not true LRU?
**Model SDE-2 Answer:**
> "True LRU requires a doubly linked list with two 8-byte pointers (16 bytes) per key, plus pointer manipulation locks on every `GET` request. For 100M keys, that is 1.6 GB of RAM burned just on list pointers.
> Redis uses **Approximated LRU**:
> * The 16-byte `redisObject` header stores a 24-bit `lru` access timestamp.
> * When eviction is required, Redis samples $N$ random keys (configured via `maxmemory-samples`, default 5).
> * It evicts the key with the oldest `lru` timestamp from that sample pool.
> At $N=10$, approximated LRU is statistically indistinguishable from true LRU, with **0 extra bytes of memory overhead**."

---

# 4. Persistence, Copy-on-Write & Durability

### Q4.1: Walk me through the Linux Copy-on-Write (COW) mechanism during `BGSAVE`.
**Model SDE-2 Answer:**
> "When `BGSAVE` executes, the parent Redis process invokes the Linux `fork()` system call:
> 1. Linux does **not** duplicate physical RAM. It duplicates the **Page Table** (pointers to 4KB physical memory pages), taking only a few milliseconds.
> 2. The memory pages are marked as **Read-Only**.
> 3. The child process reads the static memory pages and writes them to `temp.rdb`.
> 4. If a client writes to a key while snapshotting is in progress, the CPU triggers a **Page Fault**. The Linux kernel clones that individual **4KB memory page**. The parent modifies the new page; the child reads the original snapshot page.
> 
> *The SDE-2 Production Hazard:*
> Under heavy write workloads during snapshotting, Linux duplicates millions of 4KB pages. **Redis RAM usage can surge by 50% to 100%**. If the host runs out of RAM, the Linux OOM Killer kills Redis (`SIGKILL 137`).
> *Mitigations:* Set `maxmemory` to $\le 60\%$ of host RAM, set `sysctl vm.overcommit_memory=1`, or disable snapshots on Primary and run them exclusively on Read Replicas."

---

### Q4.2: Compare AOF `appendfsync` options: `always` vs `everysec` vs `no`.
**Model SDE-2 Answer:**
> | Mode | Durability Guarantee | Max Data Loss | Throughput Impact |
> | :--- | :--- | :--- | :--- |
> | `always` | Fsync on every write command | At most current command | Collapses to disk speed (~2,000 QPS) |
> | `everysec` | Background thread fsyncs at 1Hz | Up to 1–2 seconds | Near in-memory speed (~100,000 QPS) — **Production Default** |
> | `no` | OS decides when to flush buffer | Up to 30+ seconds | Maximum throughput, weakest durability |

---

### Q4.3: What is Hybrid Persistence (`aof-use-rdb-preamble yes`)?
**Model SDE-2 Answer:**
> "Introduced in Redis 4.0 and default in Redis 5.0+, Hybrid Persistence combines the fast restart time of RDB with the minimal data loss of AOF.
> During an AOF rewrite (`BGREWRITEAOF`), Redis writes the existing in-memory dataset as a **compact binary RDB preamble** at the beginning of the file, and appends newly arrived commands as **text RESP AOF logs** at the tail.
> * On restart: Redis loads the binary RDB preamble in seconds (deserializing binary memory pages), then replays only the tiny AOF tail, providing fast RTO (Recovery Time Objective) and low RPO (Recovery Point Objective)."

---

# 5. Replication, Sentinel & High Availability

### Q5.1: What is the critical distinction between Redis Sentinel and Redis Cluster?
**Model SDE-2 Answer:**
> "**Redis Sentinel provides High Availability (Automated Failover) for a single-primary architecture.** It does **not** shard data or scale write throughput horizontally.
> **Redis Cluster provides Horizontal Sharding across multiple primary shards.** It partitions the keyspace across 16,384 hash slots, scaling both memory capacity and write throughput horizontally."

---

### Q5.2: Walk through the Sentinel Failover State Machine.
**Model SDE-2 Answer:**
> "1. **`SDOWN` (Subjective Down):** A single Sentinel cannot reach the Primary via `PING` for `down-after-milliseconds` (e.g., 30s).
> 2. **`ODOWN` (Objective Down):** The Sentinel asks peer Sentinels: `SENTINEL is-master-down-by-addr`. If $\ge$ `quorum` agree, the master transitions to `ODOWN`.
> 3. **Leader Election:** Sentinels run a Raft-like consensus protocol. A Sentinel must receive votes from a **strict majority of all configured Sentinels ($N/2 + 1$)** to become the failover leader.
> 4. **Replica Selection:** The Leader chooses the best replica using this hierarchy:
>    $$\text{Lowest } \texttt{replica-priority} \longrightarrow \text{Highest Replication Offset} \longrightarrow \text{Smallest Run ID}$$
> 5. **Promotion:** Leader sends `REPLICAOF NO ONE` to the chosen replica, reconfigures remaining replicas with `REPLICAOF new_master_ip`, and notifies clients via the `+switch-master` Pub/Sub channel."

---

### Q5.3: What is Split-Brain in Redis, and how does `min-replicas-to-write` prevent data loss?
**Model SDE-2 Answer:**
> "If a network partition isolates the Primary in a minority partition while Sentinels in the majority partition elect a new Primary:
> * Clients connected to the old Primary continue writing.
> * When the partition heals, the old Primary is demoted to a Replica. **It flushes its RAM completely to resync with the new Primary, permanently destroying all writes accepted during the partition.**
> * **Mitigation:**
>   ```text
>   min-replicas-to-write 1
>   min-replicas-max-lag 10
>   ```
>   If the Primary cannot reach at least 1 replica within 10 seconds, it **stops accepting writes and returns errors**, shielding the system from phantom write loss."

---

# 6. Redis Cluster, Sharding & Hash Slots

### Q6.1: Why does Redis Cluster use exactly 16,384 hash slots and not 65,536?
**Model SDE-2 Answer:**
> "1. **Heartbeat Packet Overhead (Gossip Protocol):** Nodes exchange cluster state continuously in heartbeat PING/PONG packets containing slot allocation bitmaps.
>    * At 16,384 slots: Bitmap size is $\frac{16,384}{8\text{ bits}} = \mathbf{2\text{ KB}}$.
>    * At 65,536 slots: Bitmap size would be $\mathbf{8\text{ KB}}$, quadrupling gossip network traffic.
> 2. **Cluster Scale Limits:** Redis Cluster is designed to scale up to ~1,000 master nodes. 16,384 slots provides ~16 slots per node at maximum scale, which is ample distribution granularity."

---

### Q6.2: Explain `MOVED` vs. `ASK` redirections in Redis Cluster.
**Model SDE-2 Answer:**
> "* **`MOVED <slot> <ip:port>` (Permanent):** The slot has completed migration to the target node. The smart client updates its local slot-to-node routing cache so future requests for that slot go directly to the new node.
> * **`ASK <slot> <ip:port>` (Ephemeral):** The slot is **currently in the process of being migrated**. The client sends an `ASKING` command to the new node, followed by the query. **The client does NOT update its local slot cache**, because unmigrated keys for that slot still reside on the old node."

---

### Q6.3: What is a `CROSSSLOT` error, and how do Hash Tags `{...}` solve it?
**Model SDE-2 Answer:**
> "Redis Cluster does not support multi-key operations (`MGET`, `MSET`, transactions, Lua scripts) if the keys reside on different shards, throwing:
> `(error) CROSSSLOT Keys in request don't hash to the same slot`
> 
> **Hash Tags `{...}` Solution:**
> If a key contains `{...}`, Redis hashes **only the string inside the braces**:
> * `user:{100}:profile` $\to$ hashes `"100"` $\to$ Slot 4120
> * `user:{100}:orders` $\to$ hashes `"100"` $\to$ Slot 4120
> Both keys are guaranteed to land on the exact same hash slot and node, enabling atomic multi-key operations."

---

### Q6.4: What is the danger of `cluster-require-full-coverage yes`?
**Model SDE-2 Answer:**
> "By default in older Redis versions, if any single slot range becomes unavailable (e.g., Master Node 3 and its replica both crash), **the entire cluster shuts down writes for all 16,384 slots**.
> In production, always set **`cluster-require-full-coverage no`**. This ensures the healthy surviving shards continue serving their assigned slots normally."

---

# 7. Distributed Locks, Redlock & Concurrency

### Q7.1: Why is releasing a distributed lock via `DEL lockKey` a critical production bug?
**Model SDE-2 Answer:**
> "Releasing via `DEL` creates a race condition under GC pauses or network latency:
> 1. Thread 1 acquires lock with 10s TTL.
> 2. Thread 1 enters a 12s GC pause.
> 3. Lock expires in Redis. Thread 2 acquires the lock.
> 4. Thread 1 wakes up and calls `DEL lockKey`.
> 5. **Thread 1 just deleted Thread 2's valid lock!**
> 6. Thread 3 acquires the lock; now Thread 2 and Thread 3 are executing the critical section concurrently.
> 
> **The Safe Release (Atomic Lua):**
> ```lua
> if redis.call("get", KEYS[1]) == ARGV[1] then
>     return redis.call("del", KEYS[1])
> else
>     return 0
> end
> ```
> Validates that the lock value matches the client's unique UUID token before deleting."

---

### Q7.2: What is Martin Kleppmann's critique of the Redlock algorithm?
**Model SDE-2 Answer:**
> "Martin Kleppmann proved that Redlock is unsafe for mutual exclusion where correctness is critical:
> 1. **Asynchronous System Pauses:** A client can experience a Stop-the-World GC pause or page fault *after* acquiring Redlock across a majority of nodes. When it wakes up, its lock validity time has passed, but it writes to the database anyway, corrupting state.
> 2. **Physical Clock Drift:** Redlock assumes nodes agree on elapsed time. An NTP clock step or leap-second jump can expire locks prematurely.
> 3. **The Fencing Token Dilemma:** True distributed mutual exclusion requires the downstream storage engine to enforce monotonically increasing **Fencing Tokens**. If the storage engine is capable of validating fencing tokens, Redlock was unnecessary in the first place.
> *Senior Verdict:* Use Redis locks for efficiency/deduplication (e.g., preventing duplicate background emails). Use ACID relational DB row locks (`SELECT FOR UPDATE`) or consensus engines (ZooKeeper/etcd) for financial state."

---

# 8. Messaging: Pub/Sub vs. Streams vs. Kafka vs. RabbitMQ

### Q8.1: Why is Redis Pub/Sub unsuitable for task queues or financial notifications?
**Model SDE-2 Answer:**
> "Redis Pub/Sub is strictly **fire-and-forget**:
> 1. **Zero Persistence:** Messages are not stored in RAM or disk. If 0 subscribers are listening when published, the message is permanently lost.
> 2. **No Replay or Offsets:** A subscriber cannot replay past events.
> 3. **Network Glitch Loss:** If a subscriber disconnects for 100ms, all messages published during that window are dropped.
> 4. **Buffer Overflow:** If a subscriber consumes slowly, Redis buffers messages in memory; once `client-output-buffer-limit pubsub` is breached, Redis forcibly terminates the subscriber connection."

---

### Q8.2: How do Redis Streams achieve crash recovery for dead workers?
**Model SDE-2 Answer:**
> "When a consumer in a consumer group reads an event via `XREADGROUP`, Redis moves the message into the consumer's **Pending Entries List (PEL)**.
> If the worker crashes before sending **`XACK`**:
> 1. The message remains recorded in the PEL.
> 2. Another worker queries stuck messages:
>    ```text
>    XPENDING stream:orders order-group - + 10
>    ```
> 3. The worker claims ownership of messages idle for $>1$ hour:
>    ```text
>    XCLAIM stream:orders order-group worker-2 3600000 <record_id>
>    ```
>    (Or automatically via Redis 6.2+ `XAUTOCLAIM`)."

---

### Q8.3: When would you reject Redis Streams in favor of Apache Kafka?
**Model SDE-2 Answer:**
> "Reject Redis Streams in favor of Kafka when:
> 1. **Data Volume & Retention:** Redis Streams store all events in **expensive RAM**. Retaining 30 days of high-throughput events would cost tens of thousands of dollars in memory. Kafka stores events on cheap sequential NVMe SSDs with tiered storage to Amazon S3 ($100\times$ cheaper).
> 2. **Partitioning Scale:** Kafka partitions can scale horizontally to hundreds of brokers; Redis Streams are bound to the single node hosting that stream key.
> 3. **Ecosystem & Connectors:** Kafka Connect, Schema Registry, and stream processing engines (Flink/Kafka Streams) provide enterprise integrations that Redis lacks."

---

# 9. Performance, Pipelining & Client-Side Caching

### Q9.1: Contrast Pipelining vs. `MGET` vs. `MULTI`/`EXEC`.
**Model SDE-2 Answer:**
> * **`MGET / MSET`:** A single native Redis command. **Strictly atomic**. Parsed once, executed in a tight C loop.
> * **Pipelining:** A **client-side network transport optimization**. Multiple commands are bundled into a single TCP packet. **NOT atomic**—commands from other client connections can interleave between pipelined commands on the server.
> * **`MULTI / EXEC`:** A **server-side queued transaction block**. All commands execute consecutively without interleaving from other clients."

---

### Q9.2: How does RESP3 Client-Side Tracking work?
**Model SDE-2 Answer:**
> "Client-Side Caching allows application instances to cache hot keys in JVM memory (e.g., Caffeine) for **0ms latency**:
> 1. Application enables tracking: `CLIENT TRACKING on`.
> 2. When the application reads `user:100`, Redis remembers that this connection cached that key.
> 3. When *any other client* mutates `user:100`, Redis pushes an asynchronous **Invalidation Message** over the RESP3 protocol to the application.
> 4. The application evicts `user:100` from its local Caffeine cache, maintaining near-instant cache coherency."

---

# 10. AWS Cloud: ElastiCache vs. Amazon MemoryDB

### Q10.1: What is the fundamental architectural difference between ElastiCache and MemoryDB?
**Model SDE-2 Answer:**
> "* **AWS ElastiCache:** An in-memory caching engine. Writes commit to RAM and stream **asynchronously** to read replicas. Primary failover can result in data loss (RPO $>0$). Write latency is sub-millisecond ($< 1\text{ms}$).
> * **Amazon MemoryDB:** A **primary transactional database**. Before acknowledging a write, data is written synchronously to a durable, multi-AZ **Distributed Transaction Log**. Guarantees **Zero Data Loss (RPO = 0)** upon node or AZ failure, with slightly higher write latency ($2-4\text{ms}$)."

---

# 11. Production Incident Triage & Live Runbooks

### Incident 1: Redis CPU at 100% and Latencies Spiking to 800ms
**Triage Runbook:**
1. **Never run `MONITOR`** (streaming commands to stdout adds 50%+ CPU load).
2. Run `SLOWLOG GET 10` to locate slow commands. Look for $O(N)$ operations (`KEYS *`, `SMEMBERS`, `HGETALL` on large keys).
3. If caused by an unoptimized Lua script: execute `SCRIPT KILL` (or `SHUTDOWN NOSAVE` if the script already executed writes).
4. Inspect `INFO clients`: look for blocked clients on `BLPOP`/`BRPOP`.

### Incident 2: Memory Reaches 95% with Active Eviction Spikes
**Triage Runbook:**
1. Run `INFO memory`: check `used_memory_rss` vs `used_memory` and `mem_fragmentation_ratio`.
2. Run `redis-cli --bigkeys` to detect runaway big keys.
3. If a 10GB rogue key is found: **NEVER run `DEL`** (freeing 10GB on the main thread freezes the server for seconds). Run **`UNLINK rogue_key`** for asynchronous background memory reclamation.
4. If fragmentation ratio $> 1.5$: run `CONFIG SET activedefrag yes`.

### Incident 3: Host Crash with Exit Code 137 (OOM Killer)
**Triage Runbook:**
1. Cause: `BGSAVE` triggered Linux Copy-on-Write page duplication during peak write traffic, pushing RAM beyond physical host memory.
2. Fix: Ensure `sysctl vm.overcommit_memory=1`.
3. Resize `maxmemory` to $\le 60\%$ of host RAM, or disable snapshots on Primary and run them exclusively on Read Replicas.

---

---

# 13. Deep Dive: Cluster Failures & Cross-Slot Scenarios

### Q13.1: A Lua script touching `cart:{user_id}` and `inventory:{item_id}` throws `CROSSSLOT`. How do you resolve this without causing a cluster hot spot?
**Model SDE-2 Answer:**
> "In Redis Cluster, all keys touched by a multi-key command, transaction, or Lua script must hash to the exact same hash slot on the same node.
> * **The Anti-Pattern:** Forcing them onto the same slot via a shared global hash tag (e.g., `{checkout}:cart:user_1` and `{checkout}:inventory:item_1`) causes **Hash Slot Skew**. All carts and all inventory across the entire business would collapse onto a single cluster shard, saturating its CPU and leaving other shards idle.
> * **The Senior Architectural Solution:** Decouple the state machines. Execute inventory reservation as an atomic $O(1)$ Lua script on the inventory shard (`inventory:{item_id}`). If successful, issue an update to the cart shard (`cart:{user_id}`). If cart mutation fails, execute an asynchronous compensating rollback on the inventory shard."

---

### Q13.2: What happens when an entire shard (Master + Replica) dies in a Redis Cluster?
**Model SDE-2 Answer:**
> "Behavior is dictated by `cluster-require-full-coverage`:
> * If set to **`yes`**: The entire cluster freezes and stops accepting writes for **all 16,384 slots**, returning `(error) CLUSTERDOWN The cluster is down`.
> * If set to **`no`**: Surviving shards continue serving their slots without interruption. Only requests targeting the orphaned slot range fail with `(error) CLUSTERDOWN Hash slot not served`.
> * *Production Rule:* Always configure `cluster-require-full-coverage no` to isolate outages to affected shards only."

