# Phase 5: Data Types & Internal Encodings

---

## 1. The Anatomy of Every Redis Key: `redisObject` (`robj`)

Every key-value pair in Redis points to a 16-byte C metadata header:

```c
struct redisObject {
    unsigned type:4;       // REDIS_STRING, REDIS_LIST, REDIS_SET, REDIS_ZSET, REDIS_HASH
    unsigned encoding:4;   // RAW, EMBSTR, INT, LISTPACK, SKIPLIST, HT, INTSET
    unsigned lru:24;      // LRU access time (seconds) or LFU frequency counter
    int refcount;          // Reference count for memory management & sharing
    void *ptr;             // 64-bit pointer to actual underlying data allocation
};
```
* **Memory Overhead:** The `redisObject` header consumes **16 bytes**. Together with the dictionary entry (`dictEntry`, 24 bytes) and Jemalloc allocation alignment, every single Redis key incurs $\approx \mathbf{48 - 56\text{ bytes}}$ of metadata before storing user data.

---

## 2. Core Data Types Deep Dive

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

---

## 3. Deep Dive into Data Structures

### A. STRING: Simple Dynamic String (SDS)
```c
struct sdshdr {
    int len;       // Length of string (O(1) strlen, no '\0' scan)
    int free;      // Allocated buffer space available
    char buf[];    // Binary safe byte array
};
```
* **$O(1)$ Length:** Plain C strings require an $O(N)$ scan to find `\0`. SDS stores `len` explicitly.
* **Binary Safe:** SDS stores arbitrary binary data (images, Protobuf, gzipped bytes) because it does not treat `\0` as an end-of-string terminator.
* **`EMBSTR` vs `RAW`:** If a string is $\le 44\text{ bytes}$, Redis allocates `redisObject` and the SDS struct together in a **single contiguous 64-byte memory chunk** (fitting into a single CPU L1 cache line). If $> 44\text{ bytes}$, it switches to `RAW` (two separate heap allocations).

### B. HASH & Redis 7.4 `HEXPIRE`
* **Internal Representation:** Small hashes are stored as a flat `listpack` (contiguous memory, zero pointer overhead). Once the number of fields or value sizes exceeds configured thresholds (`hash-max-listpack-entries 512`), Redis converts it to an open-addressing / chained `hashtable`.
* **The Redis 7.4 Feature (`HEXPIRE`):**
  Enables setting TTLs on **individual fields inside a single Hash**:
  ```text
  HEXPIRE user:1000 300 FIELDS 2 session_token temp_code
  HPEXPIRE / HTTL / HPERSIST
  ```
  Eliminates the dilemma of either storing 50 separate String keys (wasting 56 bytes of overhead per key) or writing complex custom JSON expiration wrappers.

### C. SORTED SET (ZSET): The Dual-Structure Engine
Under the hood, a ZSet maintains **TWO data structures simultaneously**:
1. **Hash Table (`dict`):** Maps `member -> score` in **$O(1)$**.
2. **Skip List (`zskiplist`):** Maintains members ordered by score, allowing **$O(\log N)$** inserts, deletes, and range lookups (`ZRANGEBYSCORE`).

```
[Hash Table]:  "Alice" ──► 100
               "Bob"   ──► 250

[Skip List]:
Level 3:  [Head] ─────────────────────────────► [Bob: 250] ──► NULL
Level 2:  [Head] ─────────────► [Alice: 100] ──► [Bob: 250] ──► NULL
Level 1:  [Head] ──► [10] ─────► [Alice: 100] ──► [Bob: 250] ──► NULL
```
* **Why a Skip List over a Red-Black / Balanced Tree?**
  1. Range operations (`ZRANGE`) are trivial: you search to the starting node in $O(\log N)$ and walk the bottom-level forward linked list.
  2. Skip lists use less memory overhead than rebalancing AVL/Red-Black trees and require zero complex tree rotation operations during concurrent mutations.

---

## 4. Specialized Data Types

### A. BITMAP: Extreme Density Boolean Tracking
* **Internal Representation:** A Bitmap is a **Redis String** manipulated at the bit level via CPU bitwise instructions. Max offset: $2^{32}-1$.
* **100M Daily Active Users (DAU) Math:**
  $$\frac{100{,}000{,}000\text{ bits}}{8\text{ bits/byte} \times 1024 \times 1024} \approx \mathbf{11.92\text{ MB of RAM}}$$
  Calculate Weekly Active Users (WAU) with a single atomic `BITOP OR`.
* **The Trap:** Setting bit offset 2,000,000,000 on a new key allocates **250 MB of RAM immediately**, freezing the event loop during memory allocation.

### B. HYPERLOGLOG: Probabilistic Cardinality Counting
* **Algorithm:** Flajolet–Martin probabilistic counting using leading zero runs of hashed values.
* **Deterministic Footprint:** Exactly **12 KB of memory** per key, whether counting 100 items or 10 billion items.
* **Standard Error:** $\approx \mathbf{0.81\%}$.
* **Commands:** `PFADD`, `PFCOUNT`, `PFMERGE`.

### C. GEOSPATIAL: Proximity & Radius Search
* **Internal Representation:** Stored inside a **Sorted Set (ZSET)**.
* **Mechanism:** Converts `(latitude, longitude)` into a **52-bit integer Geohash** by interleaving coordinate binary bits. Proximity queries (`GEOSEARCH`) execute as range scans over the 1D sorted score index in $O(N + \log M)$.

### D. STREAMS: Log-Based Messaging
* Append-only log structured as a Radix Tree containing listpacks.
* Consumer Groups, individual message offsets, and a **Pending Entries List (PEL)** for worker failure detection and message reassignment via `XCLAIM`.

---

## 5. SDE-2 Big Keys Anti-Pattern

### Scenario: Storing 5,000,000 user IDs inside a single Set (`user:100:followers`).
1. **The Anti-Pattern (Big Key):** A Set with 5M entries is a massive "Big Key". It creates severe memory skew across cluster nodes (one shard runs out of RAM while others sit empty).
2. **Impact of `SMEMBERS`:** `SMEMBERS` is $O(N)$. For 5 million items, this command **blocks Redis's single main thread for multiple seconds**, causing all other microservices to time out. The serialized RESP response will also blow up the client output buffer (`client-output-buffer-limit`).
3. **Redesign:**
   * Never call `SMEMBERS`; use `SSCAN` for non-blocking cursor iteration.
   * Shard the Set into buckets: `user:100:followers:<hash(id)%100>`.
   * Store relationships in RDBMS / Graph DB, caching only the top 100 recent followers or total follower count in Redis.
