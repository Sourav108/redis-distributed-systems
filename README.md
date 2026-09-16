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

```
┌───────────────────────────────────────────────┬────────────────────────────────────────────────────────┐
│ Document / Guide                              │ Description & Key Contents                             │
├───────────────────────────────────────────────┼────────────────────────────────────────────────────────┤
│ 📖 REDIS_MASTER_CURRICULUM.md                 │ Complete 22-phase curriculum from basic to AWS cloud:  │
│                                               │ event loops, COW memory, Sentinel, Cluster, Lua, etc.  │
├───────────────────────────────────────────────┼────────────────────────────────────────────────────────┤
│ 🎯 docs/INTERVIEW_QUESTION_BANK.md            │ 100+ SDE-2 questions with senior model answers,        │
│                                               │ failure modes, Kleppmann Redlock critique, and traps.  │
├───────────────────────────────────────────────┼────────────────────────────────────────────────────────┤
│ 📐 docs/SYSTEM_DESIGN_BLUEPRINTS.md           │ Complete 14-step blueprints for 18 production designs: │
│                                               │ Rate limiters, flash sale, Uber drivers, leaderboards. │
├───────────────────────────────────────────────┼────────────────────────────────────────────────────────┤
│ 💻 src/main/java/com/distributed/redis/       │ 10 runnable Spring Boot 3 modules with Lettuce,        │
│                                               │ hardened Jackson serialization, and thread-safe locks. │
├───────────────────────────────────────────────┼────────────────────────────────────────────────────────┤
│ ⚡ src/main/resources/scripts/                │ Production Lua scripts: sliding-window rate limiter,   │
│                                               │ safe lock release, and atomic inventory reservation.   │
├───────────────────────────────────────────────┼────────────────────────────────────────────────────────┤
│ 🧪 src/test/java/com/distributed/redis/       │ 24 unit tests verifying lock safety, rate limits,      │
│                                               │ cache stampede prevention, and session sliding TTL.    │
└───────────────────────────────────────────────┴────────────────────────────────────────────────────────┘
```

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
