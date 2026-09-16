# Phase 7: Memory Management & Eviction Policies

---

## 1. The `maxmemory` Limit & Eviction Trigger

When Redis reaches `maxmemory`, every incoming **write command** (`SET`, `HSET`, `LPUSH`) checks the configured `maxmemory-policy`:

```
Incoming Write Command ──► Check: used_memory >= maxmemory?
                                     │
                    ┌────────────────┴────────────────┐
                    │ YES                             │ NO
                    ▼                                 ▼
         Look up maxmemory-policy               Execute Command
                    │
         ┌──────────┴──────────┐
         ▼                     ▼
    noeviction          LRU / LFU / TTL Policies
         │                     │
         ▼                     ▼
  Return OOM Error       Evict Candidate Keys Until
  (Read commands         used_memory < maxmemory,
   still succeed!)       then Execute Command
```

---

## 2. The 8 Eviction Policies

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

---

## 3. Approximated LRU: True LRU vs. Sampling

Interviewers frequently ask: *"Why doesn't Redis use a standard Doubly Linked List + Hash Map for LRU like Java's `LinkedHashMap`?"*

### The Problem with True LRU:
* A true LRU doubly linked list requires two 8-byte pointers (16 bytes) per key just for the list node. For 100M keys, that is **1.6 GB of RAM just for pointer overhead**.
* Every single `GET` request requires unlinking and re-inserting the node at the head of the list, burning CPU cycles and thrashing memory caches.

### The Redis Solution: Approximated LRU
* In the 16-byte `redisObject` header, Redis reserves **24 bits** for `lru` (recording the UNIX timestamp of the last access).
* When eviction is needed:
  1. Redis randomly samples $N$ keys (configurable via `maxmemory-samples`, default $5$).
  2. It evaluates their 24-bit `lru` timestamps.
  3. It evicts the oldest key among the sample pool.
* At $N = 10$, approximated LRU is **statistically indistinguishable from true LRU**, with **0 extra bytes of memory overhead**.

---

## 4. Memory Fragmentation: `mem_fragmentation_ratio`

In production, `INFO memory` gives you two crucial metrics:
* `used_memory`: Bytes Redis allocated for data structures.
* `used_memory_rss`: Resident Set Size (RAM the OS allocated to the Redis process).

$$\text{mem\_fragmentation\_ratio} = \frac{\text{used\_memory\_rss}}{\text{used\_memory}}$$

* **Ratio $\approx 1.0 - 1.2$:** Healthy.
* **Ratio $> 1.5$:** Severe memory fragmentation! The OS holds physical pages that Redis freed because memory allocators (Jemalloc) allocate in fixed-size powers of 2.
* **Production Fix:** Enable **active memory defragmentation** without restarting Redis:
  ```text
  CONFIG SET activedefrag yes
  ```

---

## 5. Big Keys vs. Hot Keys

```
┌──────────┬──────────────────────────────────────────┬─────────────────────────────────────────┐
│ Metric   │ Big Key (Size Problem)                   │ Hot Key (Throughput Problem)            │
├──────────┼──────────────────────────────────────────┼─────────────────────────────────────────┤
│ Concept  │ A key whose value consumes huge RAM      │ A key receiving an overwhelming QPS     │
│          │ (e.g., a Hash with 500,000 fields).      │ (e.g., 80,000 reads/sec on one key).    │
├──────────┼──────────────────────────────────────────┼─────────────────────────────────────────┤
│ Impact   │ Memory skew across cluster nodes;        │ Saturates a single Redis shard CPU/NIC; │
│          │ slow serialization blocking event loop.  │ degrades cluster even with 50 shards.   │
├──────────┼──────────────────────────────────────────┼─────────────────────────────────────────┤
│ Find via │ redis-cli --bigkeys                      │ redis-cli --hotkeys (requires LFU policy)│
│          │ MEMORY USAGE <key>                       │ MONITOR (offline analysis)              │
├──────────┼──────────────────────────────────────────┼─────────────────────────────────────────┤
│ Solution │ Shard the key into sub-keys; SSCAN/HSCAN;│ Local client-side caching (Caffeine);   │
│          │ asynchronous deletion (UNLINK).          │ read-replicas; key replication (key:1..N│
└──────────┴──────────────────────────────────────────┴─────────────────────────────────────────┘
```

> **Crucial Command Distinction:** Never run `DEL big_key` in production! Deleting a 500MB hash is an $O(N)$ memory deallocation that blocks the single thread for seconds. Use **`UNLINK big_key`**, which unlinks the key from the dictionary in $O(1)$ and reclaims memory asynchronously in a background thread.
