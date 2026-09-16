# Phase 22: The 18 Production System Designs

### The Definitive System Design Blueprint for SDE-2 & Senior Backend Engineering Interviews

In senior system design interviews, candidates are often evaluated on whether they treat Redis as a naive key-value cache or as a versatile distributed systems building block. This phase breaks down the **18 core production architectures** powered by Redis.

Each architecture follows the **Senior Architectural Framework**:
1. **Scale & Capacity Estimation** (QPS, throughput, memory sizing)
2. **Key Schema & Data Structure Selection** (Internal layout & time complexity)
3. **End-to-End Architectural Flow** (ASCII sequence & component topology)
4. **Resilience, Edge Cases & Race Conditions** (Failovers, hot keys, stampedes)
5. **Interview Trade-offs & Deep Justifications** (Redis vs. Alternatives)

---

## Blueprint Index

1. [Distributed Multi-Tier Cache with Stampede Protection](#1-distributed-multi-tier-cache-with-stampede-protection)
2. [High-Throughput API Gateway Rate Limiter (Token Bucket)](#2-high-throughput-api-gateway-rate-limiter-token-bucket)
3. [Safe Distributed Mutex & Lock Service](#3-safe-distributed-mutex--lock-service)
4. [Real-Time Global Gaming Leaderboard](#4-real-time-global-gaming-leaderboard)
5. [Distributed Ephemeral Session Store](#5-distributed-ephemeral-session-store)
6. [Real-Time Notification & Presence Broker](#6-real-time-notification--presence-broker)
7. [Distributed Reliable Job Queue](#7-distributed-reliable-job-queue)
8. [High-Scale Distributed URL Shortener](#8-high-scale-distributed-url-shortener)
9. [Flash Sale Engine (Zero-Lock Atomic Reservation)](#9-flash-sale-engine-zero-lock-atomic-reservation)
10. [Multi-Item Inventory Reservation with SQS Compensation](#10-multi-item-inventory-reservation-with-sqs-compensation)
11. [High-Concurrency Ticket & Seat Booking Engine](#11-high-concurrency-ticket--seat-booking-engine)
12. [Real-Time Nearby Driver Dispatch (Uber / Lyft Proximity)](#12-real-time-nearby-driver-dispatch-uber--lyft-proximity)
13. [Massive Real-Time Unique Visitors (UV) Counter](#13-massive-real-time-unique-visitors-uv-counter)
14. [Distributed Financial Idempotency Service](#14-distributed-financial-idempotency-service)
15. [High-Density User Deduplication Engine (100M DAU)](#15-high-density-user-deduplication-engine-100m-dau)
16. [Social Media Timeline & Activity Feed (Hybrid Fan-Out)](#16-social-media-timeline--activity-feed-hybrid-fan-out)
17. [Sub-Millisecond API Gateway Response Cache (RESP3 Client-Side Tracking)](#17-sub-millisecond-api-gateway-response-cache-resp3-client-side-tracking)
18. [Distributed E-Commerce Shopping Cart](#18-distributed-e-commerce-shopping-cart)

---

## 1. Distributed Multi-Tier Cache with Stampede Protection

### 1.1 Scale & Capacity Estimation
* **Read Traffic:** $250{,}000\text{ QPS}$ peak.
* **Write Traffic:** $2{,}500\text{ QPS}$ (Read/Write ratio $100:1$).
* **Active Entities:** 20,000,000 products. Average payload size: $1.2\text{ KB}$.
* **RAM Requirement:**
  $$\text{Payload} = 20\text{M} \times 1.2\text{ KB} = 24\text{ GB}$$
  $$\text{Redis Overhead Buffer } (1.4\times) = 33.6\text{ GB}$$
  $$\text{With 1 Primary + 2 Read Replicas across 3 Shards: } \approx 12\text{ GB RAM per node}.$$

### 1.2 Key Schema & Data Structures
* **Key:** `product:{category_id}:{product_id}`
* **Data Type:** `STRING` (JSON or Protobuf serialized).
* **Mutex Lock Key:** `lock:product:{product_id}` (used during cache recomputation).
* **Tombstone Key:** `product:{category_id}:{product_id}` set to `"@@NULL@@"` on database 404s.

### 1.3 Architectural Flow

```
Client ──► [ API Gateway ] ──► [ Application Service ]
                                      │
               ┌──────────────────────┴──────────────────────┐
        (1) Cache Hit?                                (2) Cache Miss!
               │                                             │
               ▼                                             ▼
        [ Redis Cluster ]                         Acquire Mutex via SET NX
         Returns <1ms                             │                   │
                                          Success │                   │ Failed (Lock held)
                                                  ▼                   ▼
                                         Query Primary DB      Sleep 50ms & Retry
                                                  │
                                         SET key with Jitter
                                                  │
                                         Release Lock via Lua
```

### 1.4 Resilience & Edge Case Handling
1. **Cache Stampede (Thundering Herd):** When a high-traffic key expires, 5,000 concurrent threads would hit the DB. We enforce **Mutex Locking**: only the thread that successfully runs `SET lock:product:100 <uuid> NX PX 5000` is allowed to query the database. All other threads sleep for 50ms and retry reading from Redis.
2. **Cache Avalanche:** Add random TTL jitter: $\text{TTL} = 86400 + \text{rand}(0, 1800)\text{ seconds}$. Keys expire smoothly over a 30-minute window rather than simultaneously.
3. **Cache Penetration:** Malicious queries for `id = -99999` bypass Redis. Mitigated with a **Bloom Filter** at the gateway layer, and by caching `"@@NULL@@"` with a 60-second TTL if the DB returns no record.
4. **Replication Lag Stale Reads:** Handled using **Delayed Double Deletion**:
   * Delete Redis key.
   * Update Primary DB.
   * Send async delayed task (via SQS/Celery) to delete Redis key again after 500ms (covering DB read-replica replication lag).

### 1.5 Interview Justification
* **Why Redis over Memcached?** Redis supports cluster sharding, atomic Lua mutex acquisition, and native data structures for negative caching.

---

## 2. High-Throughput API Gateway Rate Limiter (Token Bucket)

### 2.1 Scale & Capacity Estimation
* **Scale:** $500{,}000\text{ QPS}$ globally across 50 API Gateway instances.
* **Users:** 10,000,000 active API clients. Rate limit: 100 requests per minute per IP/API token.
* **Storage per Client:** Small Hash storing `tokens` (float) and `last_updated` (epoch ms) $\approx 100\text{ bytes}$.
* **Total RAM:** $10\text{M} \times 100\text{ B} \times 1.4 \approx 1.4\text{ GB}$.

### 2.2 Key Schema & Data Structures
* **Key:** `ratelimit:{client_id}`
* **Data Type:** `HASH`
  * Field `tokens`: Current remaining token count.
  * Field `last_refreshed`: Millisecond timestamp of last token refill.

### 2.3 Architectural Flow & Lua Script

```
Request ──► [ API Gateway ]
                 │
                 ├── (1) Evaluates Local Gateway In-Memory Token Cache (Batching)
                 │       • If local tokens available: Pass immediately (0ms)
                 │
                 └── (2) If local batch exhausted: Call Redis Lua Script
                         │
                         ▼
             [ Redis Cluster Primary ]
             Executes Token Bucket Lua
             Returns: [allowed (0/1), remaining_tokens, retry_after_ms]
```

#### Token Bucket Atomic Lua Script
```lua
local key = KEYS[1]
local capacity = tonumber(ARGV[1])
local refill_rate = tonumber(ARGV[2]) -- tokens per millisecond
local requested = tonumber(ARGV[3])
local now = tonumber(ARGV[4])
local ttl = tonumber(ARGV[5])

local data = redis.call("HMGET", key, "tokens", "last_refreshed")
local tokens = tonumber(data[1])
local last_refreshed = tonumber(data[2])

if not tokens then
    tokens = capacity
    last_refreshed = now
else
    local delta = math.max(0, now - last_refreshed)
    tokens = math.min(capacity, tokens + (delta * refill_rate))
    last_refreshed = now
end

if tokens >= requested then
    tokens = tokens - requested
    redis.call("HMSET", key, "tokens", tokens, "last_refreshed", last_refreshed)
    redis.call("EXPIRE", key, ttl)
    return {1, math.floor(tokens)}
else
    redis.call("HMSET", key, "tokens", tokens, "last_refreshed", last_refreshed)
    redis.call("EXPIRE", key, ttl)
    return {0, math.floor(tokens)}
end
```

### 2.4 Resilience & Edge Cases
* **Gateway Batching Optimization:** To avoid $500\text{k QPS}$ hitting Redis directly, each gateway instance requests tokens in batches (e.g., claims 20 tokens at once from Redis) and decrements them in local JVM memory. This reduces Redis QPS from $500{,}000$ to $25{,}000$.
* **Fail-Open Policy:** If the Redis cluster experiences a network partition or responds with latency $>15\text{ms}$, the gateway logs an alert and **fails open** (allows the request through). Rate limiting must never bring down core business revenue.

---

## 3. Safe Distributed Mutex & Lock Service

### 3.1 Scale & Capacity Estimation
* **Traffic:** $30{,}000\text{ lock requests/sec}$.
* **Active Locks:** $\approx 50{,}000$ concurrent locks held at any millisecond.
* **Duration:** Locks held for $200\text{ms}$ to $5\text{s}$. Memory footprint: $< 50\text{ MB}$.

### 3.2 Key Schema & Data Structures
* **Key:** `lock:resource:{resource_id}`
* **Data Type:** `STRING` storing `<fencing_token>:<client_uuid>:<thread_id>`

### 3.3 Architectural Flow & Lock Lifecycle

```
Microservice Node A                               Redis Primary
        │                                               │
        ├── (1) SET lock:order:101 UUID_A NX PX 10000 ─►│ Lock Created (OK)
        │                                               │
        ├── (2) Start Background Watchdog Thread        │
        │       (Renews every 3.3s via PEXPIRE)         │
        │                                               │
        ├── (3) Execute Business Logic (e.g., Payment)  │
        │                                               │
        ├── (4) Stop Watchdog Thread                    │
        │                                               │
        └── (5) Execute Atomic Safe Release Lua ───────►│ Verify UUID_A == Value
                                                        │ then DEL.
```

### 3.4 Resilience & Martin Kleppmann Fencing Tokens
* **The GC Pause Race:** If Node A halts for 12 seconds in a Full GC, the lock expires. Node B acquires the lock. When Node A wakes up, both Node A and Node B think they own the lock.
* **Safe Release Lua Script:**
  ```lua
  if redis.call("get", KEYS[1]) == ARGV[1] then
      return redis.call("del", KEYS[1])
  else
      return 0
  end
  ```
* **Storage Fencing Tokens:** For write paths touching a database, Redis returns a monotonically increasing sequence counter (`INCR lock:counter`). Node A receives counter `31`; Node B receives `32`. The database enforces `UPDATE accounts SET balance = ... WHERE id = 101 AND fence_token < 32`. Node A's delayed write (`fence = 31`) is rejected by the database.

---

## 4. Real-Time Global Gaming Leaderboard

### 4.1 Scale & Capacity Estimation
* **Total Players:** 50,000,000 registered; 5,000,000 Daily Active Users (DAU).
* **Write Traffic:** $50{,}000\text{ score updates/sec}$.
* **Read Traffic:** $100{,}000\text{ QPS}$ fetching Top-100 or Player Personal Rank.
* **Memory Estimation:**
  * Member ID: 64-bit integer ($8\text{ bytes}$). Score: double-precision float ($8\text{ bytes}$).
  * Sorted Set internal skip list + dict overhead: $\approx 80\text{ bytes}$ per entry.
  * Total RAM for 50M users: $50\text{M} \times 80\text{ B} \approx 4.0\text{ GB}$.

### 4.2 Key Schema & Data Structures
* **Key:** `leaderboard:season:{season_id}:global`
* **Data Type:** `SORTED SET (ZSET)`

### 4.3 Architectural Flow

```
Game Server ──► [ Kafka Topic: score-events ]
                       │
                       ▼
             [ Ingestion Worker (Flink / Go) ]
             • Buffers scores over 500ms tumbling window
             • Pipelines updates to Redis
                       │
                       ▼
             [ Redis Primary ] ──► (Async Rep) ──► [ Redis Read Replicas (x4) ]
             • ZINCRBY / ZADD                              │
             • Skip list update in O(log N)                ▼
                                                    Clients Query Ranks:
                                                    • ZREVRANGE 0 99 WITHSCORES (Top 100)
                                                    • ZREVRANK player_id (Player Rank)
```

### 4.4 Advanced Rank Mechanics
* **Ties Handling:** If Player A and Player B both have 1,500 points, who is ranked higher? Encode the timestamp of achievement into the fractional part of the score:
  $$\text{Composite Score} = \text{Points} + \left(1 - \frac{\text{Timestamp}}{10^{13}}\right)$$
  The player who reached 1,500 points earlier gets a slightly higher fractional score and wins the tie.
* **Leaderboard Sharding:** For multi-million player games, maintain regional leaderboards (`leaderboard:eu`, `leaderboard:na`) and an aggregate global leaderboard updated asynchronously.

---

## 5. Distributed Ephemeral Session Store

### 5.1 Scale & Capacity Estimation
* **Active Concurrent Sessions:** 30,000,000 sessions.
* **Session Payload:** User ID, role, permissions, device fingerprint ($\approx 600\text{ bytes}$).
* **TTL:** 30 minutes of sliding inactivity.
* **Memory Requirement:**
  $$30\text{M} \times 600\text{ B} \times 1.4 \approx 25.2\text{ GB RAM}.$$

### 5.2 Key Schema & Data Structures
* **Key:** `session:{session_token}`
* **Data Type:** `HASH` (or compressed Protobuf `STRING`).

### 5.3 Architectural Flow & Sliding Expiration

```
Client ──► Authorization: Bearer <session_token> ──► [ Auth Interceptor ]
                                                           │
                                                           ▼
                                                    [ Redis Cluster ]
                                                    `GETEX session:{token} EX 1800`
                                                    • Fetches session
                                                    • Atomically resets TTL to 30 mins
                                                           │
                                            ┌──────────────┴──────────────┐
                                            ▼                             ▼
                                         Found                      Missing / Expired
                                      Pass Request                   Return HTTP 401
```

### 5.4 Instant Invalidation (Logout & Revocation)
* **Single Logout:** `DEL session:{session_token}`
* **Global User Revocation ("Log out from all devices"):**
  * Maintain a secondary set of active session tokens per user: `user:sessions:{user_id}`.
  * When revoking: fetch all session IDs from the set, pipeline `DEL` commands across them, then delete the index set.
  * Alternatively, store `user:min_auth_timestamp:{user_id} = <epoch>`. If a session was created before that epoch, treat it as revoked without deleting individual keys.

---

## 6. Real-Time Notification & Presence Broker

### 6.1 Scale & Capacity Estimation
* **Concurrent Connected Users:** 2,000,000 WebSocket connections.
* **Message Ingestion:** $20{,}000\text{ messages/sec}$.
* **Presence Heartbeat:** Every 30 seconds per client.

### 6.2 Key Schema & Data Structures
* **Ephemeral Notification Channel:** Redis `PUB/SUB` (`channel:user:{user_id}`).
* **Persistent Offline Notification Inbox:** Redis `STREAMS` (`stream:inbox:{user_id}`).
* **Presence Registry:** Redis `STRING` with TTL (`presence:{user_id}` with 45s TTL).

### 6.3 Architectural Flow

```
User A (Sender) ──► [ Chat Service ]
                           │
             ┌─────────────┴─────────────┐
             ▼                           ▼
  [ Redis Pub/Sub ]              [ Redis Stream ]
  channel:user:B                 stream:inbox:B (Persistent Log)
         │                               │
         ▼                               ▼
  [ WebSocket Gateway ]          Read when User B reconnects
  (Where User B is connected)    via XREAD COUNT 50
         │
         ▼
  Delivered to User B (0ms)
```

### 6.4 Why Pub/Sub Alone Fails for Chat & Notifications
* Standard Redis Pub/Sub has **zero persistence and zero buffering**. If User B drops connection for 2 seconds while moving between Wi-Fi towers, all Pub/Sub messages sent during that window are permanently lost.
* **Solution:** Pub/Sub notifies active WebSocket connections for instant UI rendering; Redis Streams (or Kafka) persists the message log with retention policies (`MAXLEN ~ 500`).

---

## 7. Distributed Reliable Job Queue

### 7.1 Scale & Capacity Estimation
* **Throughput:** $15{,}000\text{ jobs/sec}$.
* **Worker Cluster:** 100 worker pods consuming and processing tasks.
* **SLA:** At-least-once delivery; zero task drop even if workers crash mid-execution.

### 7.2 Key Schema & Data Structures
* **Queue Stream:** `stream:tasks:{queue_name}`
* **Consumer Group:** `task_workers`
* **Dead Letter Stream:** `stream:tasks:{queue_name}:dlq`

### 7.3 End-to-End Processing & Crash Recovery Lifecycle

```
Producer ──► `XADD stream:tasks:email * payload "..."`
                    │
                    ▼
          [ Redis Stream: stream:tasks:email ]
                    │
                    ▼
Worker Pod 1 ──► `XREADGROUP GROUP task_workers worker_1 COUNT 10 STREAMS stream:tasks:email >`
                    │
                    ├── Moves message to Pending Entries List (PEL)
                    ├── Executes Task...
                    │
                    ├── Success ──► `XACK stream:tasks:email task_workers <msg_id>`
                    │
                    └── Worker Crashes! ──► Message remains in PEL
                                                   │
                                                   ▼
Standby Supervisor ──► `XPENDING stream:tasks:email task_workers - + 10`
                       • Detects message idle time > 60,000ms
                       • Calls `XCLAIM ... worker_2 60000 <msg_id>`
                       • Worker 2 takes over and completes job!
```

---

## 8. High-Scale Distributed URL Shortener

### 8.1 Scale & Capacity Estimation
* **Write Traffic:** $2{,}000\text{ new URLs created/sec}$.
* **Read Traffic:** $100{,}000\text{ redirections/sec}$ ($50:1$ Read/Write ratio).
* **Storage:** 1 billion URLs stored across 3 years.
* **Key Size:** 7-character Base62 string (`62^7 \approx 3.5\text{ trillion}$ combinations).

### 8.2 Key Schema & Data Structures
* **Distributed ID Counter:** `url:global_counter` (`STRING` incremented via `INCRBY`).
* **Cache Key:** `url:short:{short_code}` (`STRING` storing long URL with 30-day TTL).

### 8.3 Architectural Flow

```
1. Write Path (Shorten):
   Client ──► [ Shortener Service ]
                     │
                     ├── (1) INCRBY url:global_counter 1 (e.g., returns 12,504,891)
                     ├── (2) Base62 Encode ID ──► "b9kL"
                     ├── (3) Insert to PostgreSQL (b9kL ──► https://example.com/very/long)
                     └── (4) SET url:short:b9kL "https://example.com/..." EX 2592000

2. Read Path (Redirect):
   Client ──► GET /b9kL ──► [ API Gateway ]
                                  │
                                  ├── Check Redis: GET url:short:b9kL
                                  │   ├── Hit (<1ms): Return HTTP 301/302 Redirect
                                  │   └── Miss: Query Postgres ──► Set Redis ──► Redirect
```

---

## 9. Flash Sale Engine (Zero-Lock Atomic Reservation)

### 9.1 Scale & Capacity Estimation
* **Inventory:** 2,000 PlayStation 5 consoles.
* **Concurrent Users:** 200,000 users clicking "Buy Now" in the first 2 seconds ($100{,}000\text{ QPS}$).
* **Goal:** **Strictly zero overselling**, zero database locks during the traffic spike, $100\%$ inventory recovery for unpaid orders.

### 9.2 Key Schema & Data Structures
* `stock:{item_id}`: `STRING` storing remaining available units (e.g., `2000`).
* `buyers:{item_id}`: `SET` storing `user_id`s who already secured a reservation.

### 9.3 Zero-Lock Reservation Lua Script
```lua
-- KEYS[1] = stock:{item_id}
-- KEYS[2] = buyers:{item_id}
-- ARGV[1] = user_id

-- 1. Check if user already reserved (1 item per customer rule)
if redis.call("SISMEMBER", KEYS[2], ARGV[1]) == 1 then
    return -1 -- ALREADY_PURCHASED
end

-- 2. Check current stock
local current_stock = tonumber(redis.call("GET", KEYS[1]) or "0")
if current_stock <= 0 then
    return 0 -- SOLD_OUT
end

-- 3. Atomically decrement stock and register buyer
redis.call("DECR", KEYS[1])
redis.call("SADD", KEYS[2], ARGV[1])

return 1 -- RESERVATION_SUCCESS
```

### 9.4 Architectural Flow

```
200,000 Users ──► [ API Gateway ]
                         │
                         ▼
             [ Flash Sale Microservice ]
                         │
                         ▼ (Execute Atomic Lua)
                [ Redis Primary ]
                         │
         ┌───────────────┴───────────────┐
         ▼                               ▼
    Returns 1 (Success)             Returns 0 or -1 (Rejected)
    (Exactly 2,000 Users)           (198,000 Users rejected in <1ms)
         │                               │
         ▼                               ▼
    Push Order Token to Kafka       Return HTTP 409 "Sold Out"
         │                          (Zero Database Load!)
         ▼
    Async Order Creation & Payment
```

---

## 10. Multi-Item Inventory Reservation with SQS Compensation

### 10.1 Scale & Capacity Estimation
* **E-Commerce Checkout:** Orders containing multiple distinct SKUs (e.g., 2 shirts, 1 pair of shoes, 3 socks).
* **Hold Time:** 15 minutes to complete payment before inventory returns to stock.

### 10.2 Architectural Flow

```
Checkout ──► [ Order Service ] ──► (1) Executes Multi-Item Lua Script on Redis
                                       • Atomically decrements all SKUs
                                       • Stores reservation hash: `reservation:{order_id}`
                                       │
                                       ├── (2) Publish 15-Minute Delayed Message to AWS SQS
                                       │
                                       └── (3) User completes payment within 15 min?
                                               │
                                       ┌───────┴───────┐
                                       ▼ YES           ▼ NO (Timeout)
                                Commit Order to DB    SQS triggers Compensation Worker:
                                Delete Redis Resv.    • Executes Rollback Lua on Redis
                                                      • INCR inventory back to stock!
```

---

## 11. High-Concurrency Ticket & Seat Booking Engine

### 11.1 Problem Statement & Anti-Patterns
* **The Anti-Pattern:** Storing 60,000 stadium seats in a single JSON document or looping through a 60,000-element list in Lua. This blocks the Redis single thread for hundreds of milliseconds.
* **The Production Solution:** Pre-indexed Set partitions per section.

### 11.2 Key Schema & Data Structures
* `seats:available:{venue_id}:{section_id}`: `SET` containing seat identifiers (`"A-1"`, `"A-2"`).
* `seat:status:{venue_id}:{seat_id}`: `HASH` (`status`: `"HELD"`, `held_by`: `"user_10"`, `expires_at`: `1770000000`).

### 11.3 Booking Flow
1. **Seat Allocation:** To reserve 2 seats in Section 102:
   ```redis
   SPOP seats:available:venue_1:sec_102 2
   ```
   `SPOP` runs in $O(1)$ time, returning 2 random available seat numbers without locks or race conditions.
2. Mark seats as held with a 10-minute expiration.
3. If payment fails, push seats back into the available pool:
   ```redis
   SADD seats:available:venue_1:sec_102 "A-1" "A-2"
   ```

---

## 12. Real-Time Nearby Driver Dispatch (Uber / Lyft Proximity)

### 12.1 Scale & Capacity Estimation
* **Active Drivers:** 1,000,000 drivers transmitting GPS locations every 4 seconds ($250{,}000\text{ updates/sec}$).
* **Passenger Ride Requests:** $20{,}000\text{ searches/sec}$ searching for nearest 10 drivers within $5\text{ km}$.

### 12.2 Key Schema & Data Structures
* **Key:** `drivers:geo:{city_id}` (e.g., `drivers:geo:nyc`, `drivers:geo:london`)
* **Data Type:** `GEOSPATIAL` (Sorted Set backed by 52-bit Geohash integer scores).

### 12.3 Commands & Search Mechanics
1. **Driver GPS Ingestion (Pipelined):**
   ```redis
   GEOADD drivers:geo:nyc -73.9857 40.7484 "driver_401"
   ```
2. **Finding Nearest 10 Drivers:**
   ```redis
   GEOSEARCH drivers:geo:nyc FROMLONLAT -73.9851 40.7488 BYRADIUS 5 km WITHDIST WITHCOORD ASC COUNT 10
   ```
3. **Internal Mechanics:** Redis converts the (longitude, latitude) into a **52-bit Geohash integer** and inserts it into a Sorted Set. The radial search translates into a contiguous 1D range scan over the skip list, returning nearby coordinates in $< 1.5\text{ms}$.

---

## 13. Massive Real-Time Unique Visitors (UV) Counter

### 13.1 Scale & Capacity Estimation
* **Scale:** 500,000,000 page views per day across 200,000 distinct article URLs.
* **Requirement:** Track exact unique visitor counts per article per day.
* **The Naive Disaster:** Using Redis Sets (`SADD uv:article:100 user_id`). If 1M users visit an article:
  $$1\text{M} \times 8\text{ bytes} \approx 8\text{ MB per article} \times 200\text{k articles} = 1.6\text{ TB of RAM!}$$
* **The Production Solution:** **HyperLogLog (HLL)**.
  * Every HLL consumes **strictly 12 KB of RAM**, regardless of whether it counts 10 visitors or 100,000,000 visitors.
  * Standard statistical error rate: $\approx 0.81\%$.
  * Total RAM for 200,000 articles: $200\text{k} \times 12\text{ KB} \approx 2.4\text{ GB}$ ($99.85\%$ memory reduction!).

### 13.2 Commands
```redis
-- Register page visit
PFADD uv:article:100:2026-09-16 "user_ip_fingerprint_8471"

-- Get daily unique count
PFCOUNT uv:article:100:2026-09-16

-- Merge 7 days of HLLs into a weekly unique visitor count
PFMERGE uv:article:100:week_37 uv:article:100:2026-09-15 uv:article:100:2026-09-16
```

---

## 14. Distributed Financial Idempotency Service

### 14.1 Problem & Scale
* **Scale:** $25{,}000\text{ payment webhook requests/sec}$ from Stripe/PayPal.
* **Risk:** Double-charging a customer due to network timeouts and aggressive client retries.

### 14.2 Key Schema & Data Structures
* `idempotency:{idempotency_key}`: `STRING` storing execution state and payload.

### 14.3 The Two-Phase State Machine
```
Phase 1 (Lock Acquisition):
  SET idempotency:pay_89127 "IN_PROGRESS" NX EX 120
  ├── Returns 1 (Acquired): Proceed to call Payment Gateway.
  └── Returns 0 (Conflict): Another thread is currently processing!
      Return HTTP 409 "Request in progress".

Phase 2 (Completion & Caching):
  Payment Gateway succeeds.
  SET idempotency:pay_89127 '{"status":"SUCCESS","charge_id":"ch_123"}' XX EX 86400

Phase 3 (Retry Handling):
  If identical request arrives 5 minutes later:
  SET NX returns 0.
  Thread reads value: Returns cached JSON response immediately with HTTP 200.
```

---

## 15. High-Density User Deduplication Engine (100M DAU)

### 15.1 Scale & Capacity Estimation
* **Daily Active Users:** 100,000,000 unique users.
* **User Identifiers:** Monotonically assigned sequential integers (`1` to `100,000,000`).
* **Memory using Bitmaps:**
  $$\frac{100{,}000{,}000\text{ bits}}{8\text{ bits/byte}} = 12{,}500{,}000\text{ bytes} \approx 11.92\text{ MB per day!}$$
  Tracking an entire year of 100M DAU takes only $4.3\text{ GB of RAM}$.

### 15.2 Commands & Retention Analytics
```redis
-- User 45,901,234 logs in on Monday
SETBIT dau:2026-09-14 45901234 1

-- Count total active users on Monday
BITCOUNT dau:2026-09-14

-- Calculate Weekly Active Users (WAU) who logged in on Mon OR Tue
BITOP OR wau:week_37 dau:2026-09-14 dau:2026-09-15

-- Calculate User Retention: Users who logged in on Mon AND Tue
BITOP AND retained:mon_tue dau:2026-09-14 dau:2026-09-15
```

---

## 16. Social Media Timeline & Activity Feed (Hybrid Fan-Out)

### 16.1 Scale & The Celebrity Problem
* **Normal User:** 200 followers. Writing to 200 follower timelines takes $< 2\text{ms}$.
* **Celebrity User:** 50,000,000 followers. Pushing one tweet to 50M lists generates 50M Redis write operations, crashing the cluster.

### 16.2 The Hybrid Architecture

```
User Posts ──► [ Feed Service ]
                     │
         ┌───────────┴───────────┐
         ▼                       ▼
    Followers < 25,000      Celebrity (Followers >= 25,000)
    (Fan-out on Write)      (Fan-out on Read)
         │                       │
         ▼                       ▼
    Push post_id to each    Write strictly to Celebrity Outbox:
    follower's timeline:    `LPUSH outbox:celeb_id post_id`
    `LPUSH timeline:f_id`
    `LTRIM timeline:f_id 0 799`
```

### 16.3 Feed Assembly on Read
When a normal user opens their feed:
1. Fetch their personal timeline: `LRANGE timeline:{user_id} 0 100`.
2. Fetch the outboxes of the 5 celebrities they follow: `LRANGE outbox:{celeb_id} 0 20`.
3. Merge and sort the lists in JVM memory in $< 3\text{ms}$.

---

## 17. Sub-Millisecond API Gateway Response Cache (RESP3 Client-Side Tracking)

### 17.1 Problem & Scale
* **Scale:** $1{,}000{,}000\text{ QPS}$ reading catalog categories and product metadata.
* **Network Hop Constraint:** Even a sub-millisecond Redis network hop ($0.5\text{ms}$) adds overhead at $1\text{M QPS}$.
* **Goal:** **$0\text{ ms}$ local JVM in-memory reads** while maintaining instant cache coherency when data changes.

### 17.2 Architecture with RESP3 Client Tracking

```
[ API Gateway Instance ] ◄──── (RESP3 Invalidation Push) ──── [ Redis Primary ]
  • Local Caffeine Cache                                             ▲
  • Reads take 0ms (RAM)                                             │
         │                                                           │
         ▼ (Cache Miss)                                              │
  Read from Redis + Subscribe to Key Invalidation                    │
                                                                     │
Admin Updates Catalog ──► `SET category:electronics "..."` ─────────┘
                          Redis broadcasts invalidation message to all gateways!
                          Gateways evict entry from local Caffeine in 1ms.
```

---

## 18. Distributed E-Commerce Shopping Cart

### 18.1 Scale & Requirements
* **Active Carts:** 10,000,000 shopping carts.
* **Operations:** Add item, increment quantity, remove item, clear cart, apply coupon.
* **Cluster Sharding Requirement:** Cart items, applied coupons, and checkout locks for a single user must reside on the **exact same Redis Cluster hash slot** to allow atomic multi-key transactions without `CROSSSLOT` errors.

### 18.2 Hash Tag Key Design & Operations
* **Cart Key:** `cart:{user:10948}`
* **Coupon Key:** `coupon:{user:10948}`
* **Lock Key:** `lock:{user:10948}`
Because all three keys contain the exact same `{user:10948}` hash tag, Redis hashes only the string inside the curly braces:
$$\text{Slot} = \text{CRC16}("user:10948") \pmod{16384}$$
All keys are guaranteed to reside on the same cluster node!

### 18.3 Commands
```redis
-- Add 2 units of SKU 402
HINCRBY cart:{user:10948} "sku:402" 2

-- View entire cart
HGETALL cart:{user:10948}

-- Remove SKU 402
HDEL cart:{user:10948} "sku:402"

-- Set 14-day inactivity TTL
EXPIRE cart:{user:10948} 1209600
```

---

## System Design Interview Summary Matrix

| Design Target | Primary Redis Structure | Key Latency | Memory Footprint | Primary Failure Mode & Mitigation |
| :--- | :--- | :--- | :--- | :--- |
| **Distributed Cache** | `STRING` | $< 1\text{ms}$ | Medium | Cache stampede $\to$ Mutex lock with `SET NX PX` |
| **Rate Limiter** | `HASH` / Lua | $< 1\text{ms}$ | Low | Redis timeout $\to$ Fail-open policy |
| **Distributed Lock** | `STRING` | $< 1\text{ms}$ | Minimal | Lock expiration during GC $\to$ Fencing tokens |
| **Leaderboard** | `SORTED SET (ZSET)` | $< 2\text{ms}$ | Medium | High write load $\to$ Kafka ingestion batching |
| **Session Store** | `HASH` / `STRING` | $< 1\text{ms}$ | High | Session loss $\to$ Read replica failover |
| **Notification Broker** | `PUB/SUB` + `STREAMS` | $< 1\text{ms}$ | Low | Offline drops $\to$ Hybrid Streams persistent log |
| **Job Queue** | `STREAMS` | $< 2\text{ms}$ | Medium | Worker crash $\to$ PEL inspection + `XCLAIM` |
| **URL Shortener** | `STRING` | $< 1\text{ms}$ | Low | Counter bottleneck $\to$ Redis cluster slot range |
| **Flash Sale** | `STRING` + `SET` + Lua | $< 1\text{ms}$ | Low | Overselling $\to$ Atomic Lua check-and-decrement |
| **Inventory Resv.** | `HASH` + `STRING` | $< 1\text{ms}$ | Low | Unpaid orders $\to$ SQS 15m delayed rollback |
| **Seat Booking** | `SET` (`SPOP`) | $< 1\text{ms}$ | Low | Slow Lua loop $\to$ Pre-indexed available sets |
| **Nearby Dispatch** | `GEOSPATIAL (ZSET)` | $< 2\text{ms}$ | Medium | High update load $\to$ City-level sharding |
| **UV Counter** | `HYPERLOGLOG` | $< 1\text{ms}$ | Minimal (12KB) | Accuracy $\to$ Accepts $0.81\%$ error rate |
| **Idempotency** | `STRING` | $< 1\text{ms}$ | Low | Double charge $\to$ Two-phase `NX` $\to$ `XX` transition |
| **Deduplication** | `BITMAP` | $< 1\text{ms}$ | Minimal (12MB) | Non-integer IDs $\to$ MurmurHash / dense ID map |
| **Social Timeline** | `LIST` + `ZSET` | $< 3\text{ms}$ | High | Celebrity fan-out $\to$ Fan-out on read hybrid |
| **L1 Response Cache**| `STRING` + Tracking | $0\text{ ms}$ | Minimal | Stale memory $\to$ RESP3 push invalidation |
| **Shopping Cart** | `HASH` (Hash Tags) | $< 1\text{ms}$ | Medium | Cross-slot errors $\to$ `{user_id}` hash tags |
