# Redis Distributed Systems Master Suite & Interview Portal
### The All-In-One SDE-2 & Senior Backend Engineer Preparation Repository

[![Java](https://img.shields.io/badge/Java-17%2B-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.x-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Redis](https://img.shields.io/badge/Redis-7.2-DC382D?style=for-the-badge&logo=redis&logoColor=white)](https://redis.io/)
[![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white)](https://www.docker.com/)
[![Tests](https://img.shields.io/badge/Tests-24%20Passing-brightgreen?style=for-the-badge&logo=junit5)](https://junit.org/junit5/)

Welcome to your **single source of truth** for mastering Redis, distributed systems architecture, production operations, and SDE-2 / Senior Backend Engineer interview loops.

This repository pairs **runnable production code and tests** with **exhaustive architectural theory, 100+ interview questions, incident runbooks, and 18 complete system designs**.

---

## 📚 Master Navigation & Study Guides

| Document / Guide                              | Description & Key Contents                             |
| :---                                          | :---                                                   |
| 📖 [REDIS_MASTER_CURRICULUM.md](REDIS_MASTER_CURRICULUM.md) | Complete 22-phase curriculum from basic to AWS cloud: event loops, COW memory, Sentinel, Cluster, Lua, etc. |
| 📁 [phases/](phases/)                         | **24 Dedicated Phase Study Manuals** (Phases 0 through 22, including 21b). |
| 🎯 [docs/INTERVIEW_QUESTION_BANK.md](docs/INTERVIEW_QUESTION_BANK.md) | 100+ SDE-2 questions with senior model answers, failure modes, Kleppmann Redlock critique, and traps. |
| 📐 [docs/SYSTEM_DESIGN_BLUEPRINTS.md](docs/SYSTEM_DESIGN_BLUEPRINTS.md) | Complete 14-step blueprints for 18 production designs: Rate limiters, flash sale, Uber drivers, leaderboards. |
| 💻 [src/main/java/com/distributed/redis/](src/main/java/com/distributed/redis/) | 10 runnable Spring Boot 3 modules with Lettuce, hardened Jackson serialization, and thread-safe locks. |
| ⚡ [src/main/resources/scripts/](src/main/resources/scripts/) | Production Lua scripts: sliding-window rate limiter, safe lock release, and atomic inventory reservation. |
| 🧪 [src/test/java/com/distributed/redis/](src/test/java/com/distributed/redis/) | 24 unit tests verifying lock safety, rate limits, cache stampede prevention, and session sliding TTL. |

---

## 🧭 Comprehensive Phase-by-Phase Study Manuals

Every phase has its own dedicated in-depth study manual inside `phases/`:

| Phase | Document Link | Core Topics & Deep-Dive Mechanisms |
| :--- | :--- | :--- |
| **Phase 00** | [Phase 00: Calibration & Roadmap](phases/phase-00-calibration.md) | Self-assessment matrix, baseline calibration, 7-day SDE-2 study plan. |
| **Phase 01** | [Phase 01: Fundamentals & Mental Model](phases/phase-01-redis-fundamentals.md) | Disk I/O wall, 4 architectural personas, Redis vs Memcached, 4 pillars of speed. |
| **Phase 02** | [Phase 02: Single-Threaded Architecture](phases/phase-02-redis-architecture.md) | Latency breakdown, `ae.c` event loop, I/O multiplexing (`epoll`), Redis 6+ threaded I/O. |
| **Phase 03** | [Phase 03: Installation & Configuration](phases/phase-03-installation-and-cli.md) | Docker Compose, production `redis.conf`, Spring Boot setup, connection verification. |
| **Phase 04** | [Phase 04: Essential CLI & Production Rules](phases/phase-04-essential-cli-commands.md) | `SET NX EX`, `GETDEL`, `SCAN` reverse-binary cursor vs `KEYS *`, live diagnostics. |
| **Phase 05** | [Phase 05: Data Types & Internal Encodings](phases/phase-05-data-types-and-structures.md) | `redisObject`, SDS strings (EMBSTR vs RAW), Skiplists, Redis 7.4 `HEXPIRE`, Bitmaps, HLL. |
| **Phase 06** | [Phase 06: TTL & Key Expiration](phases/phase-06-ttl-and-expiration.md) | Passive lazy expiry vs 10Hz active sampling, expiration cascade prevention, TTL jitter. |
| **Phase 07** | [Phase 07: Memory Management & Eviction](phases/phase-07-memory-management-and-eviction.md) | 8 eviction policies, Approximated LRU vs True LRU, jemalloc fragmentation, `UNLINK` vs `DEL`. |
| **Phase 08** | [Phase 08: Atomicity & Transactions](phases/phase-08-atomicity-and-transactions.md) | `MULTI`/`EXEC` (no rollback guarantee), `WATCH` optimistic concurrency, check-then-act fix. |
| **Phase 09** | [Phase 09: Redis as a Cache](phases/phase-09-redis-as-a-cache.md) | 4 caching patterns, 4 disasters (Penetration, Avalanche, Stampede, Breakdown), Delayed Double Deletion. |
| **Phase 10** | [Phase 10: Spring Boot & Lettuce](phases/phase-10-redis-and-spring-boot.md) | Lettuce Netty multiplexing vs Jedis, serialization hardening, connection pools. |
| **Phase 11** | [Phase 11: Persistence (RDB & AOF)](phases/phase-11-redis-persistence.md) | Linux Copy-on-Write (`fork()`), `appendfsync` trade-offs, AOF rewrite, hybrid preamble. |
| **Phase 12** | [Phase 12: High Availability & Sentinel](phases/phase-12-high-availability-and-sentinel.md) | PSYNC replication backlog, Sentinel quorum vs leader majority, split-brain mitigation. |
| **Phase 13** | [Phase 13: Redis Cluster Sharding](phases/phase-13-redis-cluster-sharding.md) | 16,384 hash slots, CRC16 hashing, `MOVED` vs `ASK`, hash tags `{...}`, cross-slot prevention. |
| **Phase 14** | [Phase 14: Distributed Locks & Redlock](phases/phase-14-distributed-locks-and-redlock.md) | `SET NX PX`, safe release Lua, Redisson Watchdog, Redlock vs Kleppmann fencing tokens. |
| **Phase 15** | [Phase 15: Pub/Sub Messaging](phases/phase-15-pubsub-messaging.md) | Fire-and-forget mechanics, client output buffer overflow, L1 cache invalidation. |
| **Phase 16** | [Phase 16: Redis Streams](phases/phase-16-redis-streams.md) | Consumer groups, Pending Entries List (PEL), `XCLAIM` crash recovery, vs Kafka/RabbitMQ. |
| **Phase 17** | [Phase 17: Pipelining & Performance](phases/phase-17-pipelining-and-performance.md) | Network RTT economics, pipelining vs `MGET` vs `MULTI`, RESP3 client-side tracking. |
| **Phase 18** | [Phase 18: Lua Scripting & Functions](phases/phase-18-lua-scripting-and-functions.md) | `EVAL` vs `EVALSHA`, Redis 7.0 Functions, token bucket implementation, busy script timeout. |
| **Phase 19** | [Phase 19: Advanced Commands & Debugging](phases/phase-19-advanced-commands-and-debugging.md) | `SLOWLOG`, `LATENCY DOCTOR`, `MEMORY USAGE`, Bigkey hunting, 4 live incident triage runbooks. |
| **Phase 20** | [Phase 20: Security & Hardening](phases/phase-20-redis-security-and-hardening.md) | Dangerous command renaming, private network binding, non-root execution, Redis 6+ ACLs. |
| **Phase 21** | [Phase 21: Production Ops & Capacity](phases/phase-21-production-operations-and-capacity.md) | Sizing formula, critical monitoring metrics, connection leak triage, 95% memory drill. |
| **Phase 21b** | [Phase 21b: AWS ElastiCache vs MemoryDB](phases/phase-21b-aws-elasticache-vs-memorydb.md) | In-memory cache vs primary database, multi-AZ transaction log, RPO=0, driver topology refresh. |
| **Phase 22** | [Phase 22: The 18 Production System Designs](phases/phase-22-redis-system-design.md) | Complete architectural specifications for all 18 production systems with failure modes. |

---

## 🏗️ The 10 Progressive Code Modules

```
                                [ Spring Boot 3.2+ Application ]
                                               │
                                 ┌─────────────┴─────────────┐
                                 ▼                           ▼
                      [ Lettuce Driver / Netty ]    [ Jackson JSON Engine ]
                                 │                           │
                                 └─────────────┬─────────────┘
                                               │
                        ┌──────────────────────┴──────────────────────┐
                        ▼                                             ▼
             [ RedisTemplate<String, Object> ]             [ StringRedisTemplate ]
                        │                                             │
                        ├───────────────────────┬─────────────────────┤
                        ▼                       ▼                     ▼
              [ 1. Simple Cache ]      [ 4. Rate Limiter ]   [ 7. Pub/Sub Broker ]
              [ 2. TTL Jitter ]        [ 5. Dist. Lock ]     [ 8. Streams Group ]
              [ 3. Leaderboard ]       [ 6. Session Store ]  [ 9. Idempotency ]
                                                             [ 10. Stampede Cache ]
                                               │
                                               ▼
                                 [ Redis 7.2 Container / AWS ]
```

1. **Simple Cache:** [`SimpleCacheService.java`](src/main/java/com/distributed/redis/cache/SimpleCacheService.java) — Cache-Aside with hit/miss telemetry.
2. **TTL & Avalanche Defense:** [`TtlCacheService.java`](src/main/java/com/distributed/redis/cache/TtlCacheService.java) — Randomized jitter + Negative caching (`@@NULL@@`).
3. **Real-Time Leaderboard:** [`LeaderboardService.java`](src/main/java/com/distributed/redis/leaderboard/LeaderboardService.java) — Sorted Set `ZSET` ranking & Top-$K$ queries.
4. **Sliding-Window Rate Limiter:** [`SlidingWindowRateLimiter.java`](src/main/java/com/distributed/redis/ratelimiter/SlidingWindowRateLimiter.java) — Atomic Lua script over Sorted Sets.
5. **Safe Distributed Lock:** [`RedisDistributedLock.java`](src/main/java/com/distributed/redis/lock/RedisDistributedLock.java) — `SET NX PX`, safe Lua release, and `AutoCloseable` handle.
6. **Session Store:** [`SessionStoreService.java`](src/main/java/com/distributed/redis/session/SessionStoreService.java) — Redis Hashes with sliding TTL renewal.
7. **Pub/Sub Notification:** [`CacheInvalidationPublisher.java`](src/main/java/com/distributed/redis/pubsub/CacheInvalidationPublisher.java) & [`Subscriber.java`](src/main/java/com/distributed/redis/pubsub/CacheInvalidationSubscriber.java) — Cross-instance local L1 cache eviction.
8. **Streams & Messaging:** [`OrderStreamProducer.java`](src/main/java/com/distributed/redis/stream/OrderStreamProducer.java) & [`ConsumerGroup.java`](src/main/java/com/distributed/redis/stream/OrderStreamConsumerGroup.java) — `XADD` approximate trim, consumer groups, and PEL crash recovery.
9. **Idempotency Service:** [`IdempotencyService.java`](src/main/java/com/distributed/redis/idempotency/IdempotencyService.java) — Two-phase state machine (`IN_PROGRESS` $\to$ `COMPLETED`).
10. **Production Distributed Cache:** [`ProductionDistributedCache.java`](src/main/java/com/distributed/redis/cache/ProductionDistributedCache.java) — Thundering herd mutex lock, backoff, and Delayed Double Deletion.

---

## 🚀 Quickstart & Verification

### Start Redis via Docker Compose
```bash
docker compose up -d
```

### Run All 24 Unit Tests
```bash
mvn test
```

### Start Spring Boot Server
```bash
mvn spring-boot:run
```

---

## 📅 7-Day SDE-2 Interview Revision Roadmap

```
┌─────────┬──────────────────────────────────┬─────────────────────────────────────────┐
│ Day     │ Focus Area                       │ Priority Review Topics & Guides         │
├─────────┼──────────────────────────────────┼─────────────────────────────────────────┤
│ Day 1   │ Redis Internals & Latency        │ • The 4 pillars of Redis speed.         │
│         │                                  │ • Redis 6+ threaded I/O vs execution.   │
│         │                                  │ • docs/INTERVIEW_QUESTION_BANK.md (#1)  │
├─────────┼──────────────────────────────────┼─────────────────────────────────────────┤
│ Day 2   │ Data Structures & Encodings      │ • Skiplist + Hash Table in Sorted Sets. │
│         │                                  │ • SDS strings (EMBSTR vs RAW).          │
│         │                                  │ • Redis 7.4 HEXPIRE & Bitmaps.          │
│         │                                  │ • docs/INTERVIEW_QUESTION_BANK.md (#2)  │
├─────────┼──────────────────────────────────┼─────────────────────────────────────────┤
│ Day 3   │ Persistence & Memory Management  │ • Copy-on-Write page table cloning.     │
│         │                                  │ • Approximated LRU vs True LRU.         │
│         │                                  │ • Eviction vs Expiration (TTL Jitter).  │
│         │                                  │ • docs/INTERVIEW_QUESTION_BANK.md (#3,4)│
├─────────┼──────────────────────────────────┼─────────────────────────────────────────┤
│ Day 4   │ Replication, Sentinel & Cluster  │ • Sentinel quorum vs leader majority.   │
│         │                                  │ • 16,384 hash slots & Hash Tags {...}.  │
│         │                                  │ • MOVED vs ASK redirection mechanics.   │
│         │                                  │ • docs/INTERVIEW_QUESTION_BANK.md (#5,6)│
├─────────┼──────────────────────────────────┼─────────────────────────────────────────┤
│ Day 5   │ Distributed Locks & Lua Scripts  │ • SET NX PX with UUID token.            │
│         │                                  │ • Safe Lua release script.              │
│         │                                  │ • Redlock vs. Kleppmann Fencing Tokens. │
│         │                                  │ • RedisDistributedLock.java & Lua tests │
├─────────┼──────────────────────────────────┼─────────────────────────────────────────┤
│ Day 6   │ Messaging & Production Ops       │ • Pub/Sub limitations vs Streams PEL.   │
│         │                                  │ • ElastiCache vs Amazon MemoryDB.       │
│         │                                  │ • Sizing: Keys * (Size + 56B) * 1.4.    │
│         │                                  │ • docs/INTERVIEW_QUESTION_BANK.md (#8,10│
├─────────┼──────────────────────────────────┼─────────────────────────────────────────┤
│ Day 7   │ Mock System Design Whiteboard    │ • 18 Blueprints in docs/SYSTEM_DESIGN...│
│         │                                  │ • Distributed Cache (Thundering herd).  │
│         │                                  │ • Flash Sale & Rate Limiter in Lua.     │
└─────────┴──────────────────────────────────┴─────────────────────────────────────────┘
```
