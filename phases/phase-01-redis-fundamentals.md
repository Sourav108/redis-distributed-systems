# Phase 1: Redis Fundamentals & Motivation

---

## 1. What Problem Redis Solves: The Relational Disk I/O Wall

In traditional RDBMS (PostgreSQL, MySQL), data resides on disk organized into B-Trees or LSM-Trees.
* **The Latency Gap:** NVMe SSD random access latency is $\approx 100\mu\text{s} - 1\text{ms}$. RAM access latency is $\approx 100\text{ns}$ ($1,000\times - 10,000\times$ faster).
* **Concurrency Bottlenecks:** Under high write concurrency ($>50\text{k}$ QPS), traditional databases burn significant CPU cycles on page latching, Write-Ahead Logging (WAL) serialization, and row-level locks.
* **Complex Parsing Overhead:** SQL parsing, execution plans, and transaction isolation management add millisecond-level overhead to trivial key-value lookups.

**The Origin Story (2009):** Salvatore Sanfilippo (antirez) was building a real-time web log analyzer (*LLOOGG*). MySQL could not sustain the write throughput of incoming pageviews while simultaneously running real-time analytics queries. He created **RE**mote **DI**ctionary **S**erver: an in-memory networked server holding native data structures.

---

## 2. The 4 Roles of Redis in Modern Backend Architecture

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

1. **Distributed Cache:** Reduces primary RDBMS read load (e.g., product catalogs, user profiles, session tokens).
2. **In-Memory Primary Data Store:** Serves as the primary source of truth for ephemeral state demanding sub-millisecond mutations (e.g., live gaming leaderboards, shopping carts).
3. **Distributed Coordination Engine:** Provides primitives for distributed locks (`SET NX EX`), sliding-window rate limiters, and idempotency guards.
4. **Message Broker / Event Stream:** Lightweight pub/sub for real-time notifications or persistent, append-only event logs via Redis Streams.

---

## 3. Redis vs. Memcached (The Classic SDE-2 Comparison Table)

| Dimension | **Redis** | **Memcached** |
| :--- | :--- | :--- |
| **Data Structures** | Rich (Strings, Hashes, Lists, Sets, Sorted Sets, Bitmaps, Streams, HyperLogLog) | Simple Strings / Blobs only |
| **Threading Model** | Single-threaded execution; multi-threaded I/O (Redis 6+) | Pure multi-threaded (scales across CPU cores natively) |
| **Persistence** | RDB point-in-time snapshots, AOF command logs, Hybrid | **None** (purely volatile memory) |
| **High Availability & Clustering** | Native replication, Redis Sentinel (failover), Redis Cluster (16,384 hash slots) | No native clustering; relies on client-side consistent hashing (e.g., Ketama) |
| **Eviction Mechanics** | LRU, LFU, TTL-based, Random across all keys or TTL-only | LRU per slab class (can cause early eviction if slabs are fragmented) |
| **Execution Primitives** | Lua scripts, Redis Functions, Transactions (`MULTI`/`EXEC`) | Atomic operations only (`INCR`, `DECR`, `CAS` - Check and Set) |
| **When to Choose** | Default choice for microservices: structured data, atomic operations, persistence, or replication needed. | Simple, massive string caching where multi-threaded vertical scaling on a single node is the sole requirement. |

---

## 4. Why Redis is Fast: The 4 Architectural Pillars

> **Junior Answer:** *"Because it stores data in RAM."*  
> **Why that's incomplete:** Python, Java, and MySQL can also store data in RAM. Placing MySQL on a `tmpfs` RAM disk does not give it Redis throughput.

#### The 4 Senior Pillars:
1. **Pure In-Memory Storage:** All data lives in RAM without disk seek penalties. Memory access is $\approx 100\text{ ns}$ vs SSD $\approx 100{,}000\text{ ns}$.
2. **Single-Threaded Command Execution (No Lock Contention):**
   * Eliminates OS thread context-switching overhead.
   * Eliminates CPU cache thrashing.
   * **Zero concurrency control overhead:** Redis never acquires mutexes, read-write locks, or semaphores around internal data structures during command execution.
3. **Non-Blocking OS I/O Multiplexing:**
   * Utilizes kernel event loops (`epoll` on Linux, `kqueue` on macOS).
   * A single thread monitors tens of thousands of open sockets, reading and queuing commands as packets arrive.
4. **Custom Hardware-Engineered C Data Structures:**
   * Custom Simple Dynamic String (SDS) with $O(1)$ length lookup and pre-allocated buffers.
   * Sorted Sets use **Skip Lists + Hash Tables** for $O(\log N)$ updates and $O(1)$ score lookups.
   * Memory-efficient encodings (**listpack/ziplist**) pack small datasets contiguously to maximize CPU L1/L2 cache-line utilization.

---

## 5. When NOT to Use Redis (Anti-Patterns)

* **Data Exceeds RAM Budget Cost-Effectively:** Storing 50 TB of warm/cold relational data in Redis is economically irresponsible compared to NVMe-backed databases (ScyllaDB, Cassandra, DynamoDB).
* **Complex Relational Queries & Ad-Hoc Joins:** Redis does not support SQL joins, arbitrary grouping, or secondary indexing out of the box without manual index management.
* **Zero-Tolerance for Data Loss (Strict Synchronous Durability):** Redis replication is **asynchronous** by default. Even with `appendfsync always`, writing synchronously to disk collapses throughput to disk speeds.
* **Large Object Storage:** Storing multi-megabyte payloads (e.g., 20MB PDFs or images) in Redis blocks the single-threaded event loop during serialization and network transport, causing head-of-line blocking for all other clients.

---

## 6. SDE-2 Interview Questions & Model Answers

### Q1: A tech lead proposes using Redis as the primary and only database for a new FinTech banking ledger application. How do you evaluate this?
> **Model Answer:**  
> "Redis is fundamentally unsuitable as the primary ledger for a financial institution. First, durability: Redis replication to replicas is asynchronous; a primary crash before an in-memory write propagates can result in committed transactions being lost upon failover (RPO > 0). Even on a standalone node, using `appendfsync always` forces a synchronous disk write per transaction, collapsing Redis throughput down to standard disk I/O levels while still lacking relational integrity. Second, ledgers require multi-entity balance transfers with strict ACID guarantees, foreign keys, and immutable audit trails, which Redis does not support natively. The correct architecture is an ACID-compliant RDBMS or distributed SQL database (e.g., PostgreSQL, CockroachDB) as the source of truth, with Redis used strictly downstream for caching cached balance projections or rate-limiting incoming transaction attempts."

### Q2: How does Redis achieve >100k QPS on a single core using I/O Multiplexing?
> **Model Answer:**  
> "Traditional multi-threaded servers allocate one OS thread per connection, which breaks down at high scale due to 8MB thread stack allocations and severe context-switching overhead. Redis uses the Reactor pattern on top of an OS I/O multiplexer like Linux `epoll`. Thousands of client sockets are registered with `epoll` in non-blocking mode. The Redis event loop sleeps until the OS kernel notifies it that one or more socket file descriptors have incoming data in their TCP receive buffers. Redis loops through only those active descriptors, reads the command bytes into memory, executes the command against its in-memory state in single-threaded order, writes the response to the output buffer, and registers the socket for write-readiness. Because execution is strictly in-memory ($< 1\mu\text{s}$ per operation), the single thread can process $>100\text{k}$ operations per second without waiting on network I/O."
