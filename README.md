# Redis Distributed Systems Master Suite
### Production-Grade Distributed Patterns in Java, Spring Boot 3 & Redis 7.2

[![Java](https://img.shields.io/badge/Java-17%2B-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.x-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![Redis](https://img.shields.io/badge/Redis-7.2-DC382D?style=for-the-badge&logo=redis&logoColor=white)](https://redis.io/)
[![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white)](https://www.docker.com/)
[![Tests](https://img.shields.io/badge/Tests-24%20Passing-brightgreen?style=for-the-badge&logo=junit5)](https://junit.org/junit5/)

An exhaustive, interview-ready reference repository implementing **10 progressive distributed systems design patterns** using Redis and Spring Boot. Built to demonstrate high-concurrency mechanics, failure recovery, atomic Lua scripting, and production hardening for SDE-2 and Senior Backend Engineer roles.

---

## 🏗️ Architecture & Modules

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

---

## 📦 The 10 Progressive Modules

| # | Pattern / Module | Core Class | Key Mechanics & Interview Concepts |
| :--- | :--- | :--- | :--- |
| **1** | **Simple Cache** | `SimpleCacheService` | Cache-Aside pattern, lazy loading, hit/miss telemetry and ratio calculation. |
| **2** | **TTL & Avalanche Defense** | `TtlCacheService` | Jittered expiration (`base + rand(0, jitter)`), negative caching (`@@NULL@@`) to defeat Cache Penetration. |
| **3** | **Real-Time Leaderboard** | `LeaderboardService` | Redis Sorted Sets (`ZSET`): Skip List ($O(\log N)$ updates) + Hash Table ($O(1)$ lookups). Top-$K$ range queries & 1-based ranks. |
| **4** | **Sliding-Window Rate Limiter** | `SlidingWindowRateLimiter` | Atomic rolling-window enforcement via Lua (`sliding_window_rate_limiter.lua`) over Sorted Sets. Eliminates boundary burst defects. |
| **5** | **Safe Distributed Lock** | `RedisDistributedLock` | `SET NX PX` with UUID + ThreadID token. Atomic safe release via Lua (`safe_release_lock.lua`) to eliminate race conditions under GC pauses. Includes `AutoCloseable` handle. |
| **6** | **Session Store** | `SessionStoreService` | Ephemeral user session state using Redis Hashes. Sliding TTL renewal on access. |
| **7** | **Pub/Sub Notification** | `CacheInvalidationPublisher` & `Subscriber` | Cross-instance local L1 cache (Caffeine/heap) eviction broadcasting. |
| **8** | **Streams & Messaging** | `OrderStreamProducer` & `OrderStreamConsumerGroup` | Append-only event stream with approximate trimming (`MAXLEN ~ 50000`). Consumer groups (`XREADGROUP`), `XACK`, and Pending Entries List (PEL) crash recovery. |
| **9** | **Idempotency Service** | `IdempotencyService` | Two-phase state transitions (`IN_PROGRESS` $\to$ `COMPLETED` payload) to guarantee exactly-once semantics during network retries. |
| **10** | **Production Distributed Cache** | `ProductionDistributedCache` | Thundering-herd defense via distributed mutex lock, exponential spin-backoff, and **Delayed Double Deletion** against DB read-replica lag. |

---

## ⚡ Atomic Lua Scripts

Located in `src/main/resources/scripts/`:

* **`sliding_window_rate_limiter.lua`**: Atomically trims expired entries via `ZREMRANGEBYSCORE`, checks cardinality via `ZCARD`, and appends new requests with `ZADD`.
* **`safe_release_lock.lua`**: Verifies `redis.call('get', KEYS[1]) == ARGV[1]` before executing `del`, ensuring no thread releases another thread's lock.
* **`atomic_inventory_reserve.lua`**: Deduplicates buyers via `SISMEMBER`, checks available stock, and decrements stock in a single $O(1)$ server execution step.

---

## 🚀 Quickstart

### Prerequisites
* Java 17+
* Maven 3.8+
* Docker & Docker Compose

### 1. Launch Redis
```bash
docker compose up -d
```

### 2. Run Test Suite
```bash
mvn test
```

### 3. Start the Spring Boot Application
```bash
mvn spring-boot:run
```

---

## 🧪 Test Coverage Summary

```text
[INFO] Running com.distributed.redis.ratelimiter.SlidingWindowRateLimiterTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.distributed.redis.cache.ProductionDistributedCacheTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.distributed.redis.cache.TtlCacheServiceTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.distributed.redis.cache.SimpleCacheServiceTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.distributed.redis.lock.RedisDistributedLockTest
[INFO] Tests run: 5, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.distributed.redis.idempotency.IdempotencyServiceTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.distributed.redis.leaderboard.LeaderboardServiceTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0
[INFO] Running com.distributed.redis.session.SessionStoreServiceTest
[INFO] Tests run: 3, Failures: 0, Errors: 0, Skipped: 0
[INFO] 
[INFO] Results:
[INFO] Tests run: 24, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

---

## 🛡️ SDE-2 Interview Cheat Sheet & Failure Scenarios

* **Why Redis is fast:** (1) Pure in-memory operations, (2) Non-blocking single-threaded execution eliminating context switches & locks, (3) Kernel `epoll` I/O multiplexing, (4) Custom hardware-aligned C structures (SDS, listpack, skiplist).
* **Redis 6+ Threading:** Multi-threaded socket read/parse and response writing; **single-threaded command execution**.
* **Approximated LRU:** Evaluates 24-bit timestamp across $N=5$ random keys, achieving true-LRU accuracy with **0 extra bytes** of pointer overhead.
* **Copy-on-Write (COW) Memory Surges:** `BGSAVE` forks child process using Linux page tables. High write throughput duplicates 4KB pages; size `maxmemory` $\le 60\%$ of host RAM to prevent Linux OOM Killer (`SIGKILL 137`).
* **Cluster Hash Slots:** $\text{Slot} = \text{CRC16}(\text{key}) \pmod{16384}$. Use Hash Tags `{user_100}:cart` to co-locate multi-key operations on the same shard and avoid `CROSSSLOT` errors.
* **Kleppmann's Redlock Critique:** Asynchronous GC pauses cause lock expiration while paused; safe distributed locking requires storage-level **fencing tokens**.
