# Phase 0: Calibration & Baseline Assessment

---

## 1. Purpose & SDE-2 Interview Context
Before attempting deep distributed systems interviews, you must calibrate your current comfort level. In an SDE-2 or Senior Backend interview, you are evaluated not just on whether you can run basic Redis commands, but on whether you understand:
* **The Failure Modes:** What breaks when an availability zone fails, when network latency increases, or when an OOM occurs.
* **The Operating System Boundary:** How Redis interacts with the Linux kernel (e.g., `fork`, `epoll`, page tables, Copy-on-Write).
* **The Distributed Trade-offs:** CAP theorem implications (e.g., Sentinel consistency vs. Cluster partition tolerance).

---

## 2. The 6-Pillar Calibration Framework

Evaluate your current baseline from **1 to 5**:
* **1 = Novice:** Only heard of it; never touched in code.
* **2 = Junior:** Know basic syntax; used toy examples in local development.
* **3 = Mid-Level:** Used in production via frameworks (e.g., `@Cacheable`); understand theory but not internals.
* **4 = Senior / SDE-2:** Understand internal C data structures, event loops, clustering mechanics, and failure modes.
* **5 = Staff / Principal:** Can debug complex production outages, kernel page-fault spikes, and design multi-region topologies from scratch.

```
┌─────────────────────────────────────────────────────────────┬───────────────┬──────────────────────────────────────────┐
│ Competency Area                                             │ Target Score  │ Key Evaluation Checkpoint                │
├─────────────────────────────────────────────────────────────┼───────────────┼──────────────────────────────────────────┤
│ 1. Data Structures & Encodings                              │ 4 / 5         │ Skip list + Hash Table in Sorted Sets,   │
│                                                             │               │ listpacks vs hashtables, SDS strings.    │
├─────────────────────────────────────────────────────────────┼───────────────┼──────────────────────────────────────────┤
│ 2. Cache Patterns & Invalidation                            │ 4 / 5         │ Stampede mutexes, TTL Jitter, Delayed    │
│                                                             │               │ Double Deletion, negative caching.       │
├─────────────────────────────────────────────────────────────┼───────────────┼──────────────────────────────────────────┤
│ 3. Atomicity & Concurrency                                  │ 4 / 5         │ MULTI/EXEC no-rollback semantics, WATCH  │
│                                                             │               │ optimistic locking, atomic Lua scripts.  │
├─────────────────────────────────────────────────────────────┼───────────────┼──────────────────────────────────────────┤
│ 4. Persistence, Sentinel & Cluster                          │ 4 / 5         │ Linux Copy-on-Write, Sentinel quorum vs  │
│                                                             │               │ majority, 16,384 hash slots & Hash Tags. │
├─────────────────────────────────────────────────────────────┼───────────────┼──────────────────────────────────────────┤
│ 5. Distributed Locks & Redlock                              │ 4 / 5         │ SET NX PX, Lua safe release, Martin      │
│                                                             │               │ Kleppmann critique & Fencing Tokens.     │
├─────────────────────────────────────────────────────────────┼───────────────┼──────────────────────────────────────────┤
│ 6. Production Operations & AWS Cloud                        │ 4 / 5         │ 100% CPU triage, 95% memory UNLINK,      │
│                                                             │               │ AWS ElastiCache vs Amazon MemoryDB.      │
└─────────────────────────────────────────────────────────────┴───────────────┴──────────────────────────────────────────┘
```

---

## 3. The 7-Day SDE-2 Study & Calibration Schedule

* **Day 1: Fundamentals, Architecture & CLI** (Phases 1, 2, 3, 4)
  * Understand the 4 pillars of Redis speed.
  * Master the single-threaded execution vs multi-threaded I/O distinction.
* **Day 2: Data Structures & C Internals** (Phase 5)
  * Master SDS strings, quicklists, skiplists, and Redis 7.4 `HEXPIRE`.
* **Day 3: TTL, Eviction & Memory Management** (Phases 6, 7)
  * Understand approximated LRU, active vs passive expiration, and `maxmemory-policy`.
* **Day 4: Atomicity, Caching & Spring Boot** (Phases 8, 9, 10)
  * Implement stampede defense, Lettuce Netty multiplexing, and Jackson serialization.
* **Day 5: Persistence, Sentinel & Clustering** (Phases 11, 12, 13)
  * Master Linux COW, Sentinel failover consensus, and 16,384 hash slot routing.
* **Day 6: Distributed Locks, Messaging & Lua** (Phases 14, 15, 16, 17, 18)
  * Defend the Kleppmann Redlock critique, implement Lua rate limiters, and Streams PEL recovery.
* **Day 7: Operations, AWS Cloud & System Design** (Phases 19, 20, 21, 21b, 22)
  * Master live incident runbooks and practice all 18 production system designs.
