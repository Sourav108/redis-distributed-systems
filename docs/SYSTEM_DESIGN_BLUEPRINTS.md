# Redis System Design Blueprints: 18 Production Architectures
### Complete SDE-2 & Senior Backend Interview System Design Specifications

Every system design in this blueprint follows the standard 14-step senior architectural framework:
*Functional & Non-Functional Requirements $\to$ Capacity Estimation $\to$ Data Model & Keys $\to$ Architecture Flow $\to$ Failure Handling $\to$ Trade-offs*.

---

## Index of Blueprints
1. [Distributed Cache (Multi-Tier & Stampede Protected)](#1-distributed-cache)
2. [High-Throughput API Gateway Rate Limiter](#2-high-throughput-api-gateway-rate-limiter)
3. [Safe Distributed Lock Service](#3-safe-distributed-lock-service)
4. [Real-Time Global Gaming Leaderboard](#4-real-time-global-gaming-leaderboard)
5. [Distributed Ephemeral Session Store](#5-distributed-ephemeral-session-store)
6. [Real-Time Notification Broker](#6-real-time-notification-broker)
7. [Distributed Reliable Job Queue](#7-distributed-reliable-job-queue)
8. [High-Scale URL Shortener](#8-high-scale-url-shortener)
9. [Flash Sale Engine (Zero-Lock Inventory)](#9-flash-sale-engine)
10. [Inventory Reservation System](#10-inventory-reservation-system)
11. [Ticket Booking Platform](#11-ticket-booking-platform)
12. [Nearby Driver Proximity Search (Uber / Lyft)](#12-nearby-driver-proximity-search)
13. [Real-Time Unique Visitors Counter](#13-real-time-unique-visitors-counter)
14. [Distributed Financial Idempotency Service](#14-distributed-financial-idempotency-service)
15. [High-Density Deduplication Engine (100M DAU)](#15-high-density-deduplication-engine)
16. [Social Media Timeline & Activity Feed](#16-social-media-timeline--activity-feed)
17. [API Gateway Response Cache (RESP3 Client-Side)](#17-api-gateway-response-cache)
18. [High-Concurrency E-commerce Cart](#18-high-concurrency-e-commerce-cart)

---

## 1. Distributed Cache
* **Scale:** 200,000 reads/sec, 5,000 writes/sec, 50M cached entities ($1.5\text{ KB}$ avg).
* **Redis Structure:** `STRING` (`product:{cat}:id`).
* **Key Mechanisms:**
  * Cache-Aside with **Distributed Mutex Lock** on cache miss (guarantees strictly 1 thread queries the database, eliminating Cache Stampede).
  * **TTL Jitter** (`3600s + rand(0, 300s)`) preventing Cache Avalanche.
  * **Negative Caching** (`@@NULL@@` with 60s TTL) preventing Cache Penetration.
  * **Delayed Double Deletion** on write path to eliminate stale reads caused by database read-replica replication lag.

---

## 2. High-Throughput API Gateway Rate Limiter
* **Scale:** 500,000 QPS across API Gateway instances, 5M active client IPs.
* **Redis Structure:** `HASH` (`ratelimit:{client_id}` storing `tokens` and `last_refreshed`).
* **Key Mechanisms:**
  * **Token Bucket Algorithm** executed via atomic Lua script in $O(1)$ time.
  * **Local Gateway Token Batching:** API Gateway instances claim 50–100 tokens from Redis in one round-trip and decrement locally in RAM with $0\text{ ms}$ latency, cutting Redis network QPS by $95\%$.
  * **Fail-Open Strategy:** If Redis cluster times out ($>15\text{ms}$), gateway allows traffic through rather than blocking legitimate customers.

---

## 3. Safe Distributed Lock Service
* **Scale:** 50,000 lock requests/sec across 100 microservice pods.
* **Redis Structure:** `STRING` (`lock:resource:{id}`).
* **Key Mechanisms:**
  * Atomic acquisition via `SET lock:res:id <uuid_token> NX PX 10000`.
  * Safe release via Lua checking token equality before `DEL` (eliminates race condition where a thread waking from a long GC pause deletes another thread's lock).
  * AutoCloseable `LockHandle` pattern in Java for clean `try-with-resources`.

---

## 4. Real-Time Global Gaming Leaderboard
* **Scale:** 20M players, 100,000 score updates/sec, Top-100 query latency $< 5\text{ms}$.
* **Redis Structure:** `SORTED SET (ZSET)` (`leaderboard:weekly`).
* **Key Mechanisms:**
  * Skip list updates in $O(\log N)$ via `ZINCRBY` / `ZADD`.
  * Rank queries in $O(\log N)$ via `ZREVRANK` (1-based rank).
  * **Ingestion Decoupling:** Scores buffered through Kafka; consumer aggregates updates over 1s tumbling windows, collapsing $100\text{k}$ writes into $1\text{k}$ pipelined updates to Redis. Reads served by Read Replicas.

---

## 5. Distributed Ephemeral Session Store
* **Scale:** 30M concurrent active sessions.
* **Redis Structure:** `HASH` (`session:{session_id}`).
* **Key Mechanisms:**
  * Fast attribute lookup via `HGET` and bulk update via `HMSET`.
  * **Sliding TTL Renewal:** On user request activity, refresh expiration via `EXPIRE` or `GETEX`, ensuring active users are not logged out while inactive sessions auto-expire.

---

## 6. Real-Time Notification Broker
* **Scale:** 2M concurrent WebSocket connections, 50,000 notifications/sec.
* **Redis Structure:** `PUB/SUB` (ephemeral presence) + `STREAMS` (persistent notification history).
* **Key Mechanisms:**
  * Pub/Sub broadcasts presence and typing indicators to active WebSocket gateway servers.
  * Streams log offline notifications with consumer groups, ensuring unread notifications are delivered when the user reconnects.

---

## 7. Distributed Reliable Job Queue
* **Scale:** 10,000 background jobs/sec across worker clusters.
* **Redis Structure:** `STREAMS` (`stream:jobs`).
* **Key Mechanisms:**
  * Workers read using Consumer Groups: `XREADGROUP GROUP workers worker-1 COUNT 10 STREAMS stream:jobs >`.
  * Explicit completion acknowledgment: `XACK stream:jobs workers <id>`.
  * **Dead-Worker Takeover:** Standby supervisor monitors Pending Entries List via `XPENDING` and uses `XCLAIM` to reassign jobs abandoned by crashed workers.

---

## 8. High-Scale URL Shortener
* **Scale:** 10,000 short URLs created/sec, 100,000 redirections/sec.
* **Redis Structure:** `STRING` (Counter `url:global_counter` + Cache `url:short:{code}`).
* **Key Mechanisms:**
  * Generate unique 64-bit integer ID via atomic `INCRBY url:global_counter 1`.
  * Convert integer to Base62 string (`[0-9a-zA-Z]`).
  * Cache short-code to original URL mapping with Cache-Aside semantics.

---

## 9. Flash Sale Engine
* **Scale:** 100,000 users competing for 1,000 items in 3 seconds.
* **Redis Structure:** `STRING` (`stock:{item_id}`) + `SET` (`buyers:{item_id}`).
* **Key Mechanisms:**
  * **Zero Database Load:** The entire reservation executed via an atomic Lua script that checks buyer uniqueness (`SISMEMBER`), inspects stock, and decrements (`DECRBY`).
  * 99,000 failed attempts rejected directly by Redis in $< 1\mu\text{s}$.
  * 1,000 successful order tokens pushed to Kafka for asynchronous DB persistence.

---

## 10. Inventory Reservation System
* **Scale:** Multi-item checkout with 15-minute reservation hold.
* **Redis Structure:** `HASH` (`reservation:{order_id}`) + `STRING` (`inventory:{item_id}`).
* **Key Mechanisms:**
  * Atomic reservation via Lua script.
  * **Delayed Rollback Guarantee:** On reservation, publish a message to AWS SQS with a 15-minute delay. If order is unpaid after 15 minutes, consumer executes atomic rollback Lua script (`INCRBY stock` + `SREM buyers`), guaranteeing $100\%$ inventory recovery.

---

## 11. Ticket Booking Platform
* **Scale:** Concert venue with 50,000 seats.
* **Redis Structure:** `SET` (`seats:available:{section_id}`) + `HASH` (`seat:details:{seat_id}`).
* **Key Mechanisms:**
  * Never scan 50,000 seats in a Lua loop! Maintain pre-indexed Sets of available seats.
  * Seat allocation executes in $O(1)$ time via `SPOP seats:available:{section_id} <count>`.

---

## 12. Nearby Driver Proximity Search (Uber / Lyft)
* **Scale:** 1M active drivers updating GPS every 4 seconds ($250{,}000\text{ writes/sec}$).
* **Redis Structure:** `GEOSPATIAL` (Sorted Set `drivers:geo:{city}`).
* **Key Mechanisms:**
  * Drivers report `(lat, lon)` via pipelined `GEOADD`.
  * Coordinates converted to **52-bit Geohash score** inside a Sorted Set.
  * Proximity search: `GEOSEARCH drivers:geo:nyc FROMLONLAT lon lat BYRADIUS 5 km WITHDIST COUNT 10` executes as a 1D range scan in $< 2\text{ms}$.

---

## 13. Real-Time Unique Visitors Counter
* **Scale:** 500M daily pageviews across 100,000 URLs.
* **Redis Structure:** `HYPERLOGLOG` (`hll:visitors:{url}:{date}`).
* **Key Mechanisms:**
  * Probabilistic counting via `PFADD` and `PFCOUNT`.
  * **Deterministic 12 KB Memory Footprint** per URL with standard error rate of $\approx 0.81\%$.
  * Union across date ranges via `PFMERGE`.

---

## 14. Distributed Financial Idempotency Service
* **Scale:** 20,000 payment webhook attempts/sec.
* **Redis Structure:** `STRING` (`idempotency:{key}`).
* **Key Mechanisms:**
  * Two-phase state transitions:
    1. `SET idempotency:{key} "IN_PROGRESS" NX EX 120` (Execution lock).
    2. Process external payment gateway call.
    3. `SET idempotency:{key} "<result_payload>" XX EX 86400` (Cache completed response for 24h).
  * Concurrent duplicate requests receive `HTTP 409 Conflict`; completed retries receive cached result immediately.

---

## 15. High-Density Deduplication Engine (100M DAU)
* **Scale:** 100M daily active users tracked across 7 days.
* **Redis Structure:** `BITMAP` (`dau:{YYYY-MM-DD}`).
* **Key Mechanisms:**
  * User login sets bit at user ID offset: `SETBIT dau:2026-09-16 <user_id> 1`.
  * 100M users consume only $\approx \mathbf{11.9\text{ MB of RAM}}$ per day.
  * Calculate Weekly Active Users (WAU) via bitwise OR: `BITOP OR wau dau:day1 dau:day2 ... dau:day7`.

---

## 16. Social Media Timeline & Activity Feed
* **Scale:** 50M active users, hybrid fan-out model (Twitter / Instagram style).
* **Redis Structure:** `LIST` (`timeline:{user_id}`) + `SORTED SET` (`outbox:{celebrity_id}`).
* **Key Mechanisms:**
  * **Fan-out on Write for Normal Users:** Posts pushed to follower lists via `LPUSH` and capped to 800 recent items via `LTRIM 0 799`.
  * **Fan-out on Read for Celebrities (10M+ followers):** Never fan out to 10M lists! Store in celebrity outbox; follower's timeline merges their local list with celebrity outbox dynamically on read.

---

## 17. API Gateway Response Cache (RESP3 Client-Side)
* **Scale:** 1M reads/sec on catalog categories.
* **Redis Structure:** `STRING` + RESP3 Tracking.
* **Key Mechanisms:**
  * API Gateway instances cache responses in local JVM memory (Caffeine).
  * Redis `CLIENT TRACKING on` pushes invalidation messages when catalog keys change, delivering **$0\text{ ms}$ reads** with near-instant cache coherency.

---

## 18. High-Concurrency E-commerce Cart
* **Scale:** 10M active shopping carts.
* **Redis Structure:** `HASH` (`cart:{user_id}`).
* **Key Mechanisms:**
  * Items stored as field-value pairs: `HSET cart:{user_100} item_42 quantity`.
  * Increment quantities atomically via `HINCRBY cart:{user_100} item_42 1`.
  * Co-located with user coupon keys on Redis Cluster using Hash Tags `{user_100}` to prevent `CROSSSLOT` errors.
