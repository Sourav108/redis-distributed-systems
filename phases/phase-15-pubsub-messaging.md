# Phase 15: Redis Pub/Sub Architecture & Limitations

---

## 1. The Pub/Sub Architecture: Fire-and-Forget Broadcasting

```
[ Publisher ] ──► PUBLISH notifications "deploy_v2" ──► [ Redis Server ]
                                                              │
                                       ┌──────────────────────┴──────────────────────┐
                                       ▼                                             ▼
                              [ App Instance 1 ]                            [ App Instance 2 ]
                             (Active Subscriber)                           (Active Subscriber)
```

Redis Pub/Sub provides a lightweight, real-time message fan-out engine:
* `SUBSCRIBE channel`: Subscribes client to a named channel.
* `PUBLISH channel message`: Pushes message to all currently connected subscribers.
* `PSUBSCRIBE pattern`: Subscribes using glob patterns (e.g., `events:order:*`).

---

## 2. The 4 Fatal Architectural Limitations of Pub/Sub

Interviewers frequently test whether you know why Redis Pub/Sub **cannot be used as a reliable message broker**:

1. **Zero Persistence:** Redis does **not** store published messages in RAM or disk. If 0 subscribers are listening at the instant a message is published, the message **vanishes permanently**.
2. **No Message Replay or Offsets:** A newly connected subscriber cannot say *"replay messages from offset 100"*. It only sees messages arriving after the exact millisecond it connected.
3. **Network Glitch Data Loss:** If an application subscriber experiences a 200ms network disconnect, all messages published during that window are lost forever.
4. **Client Output Buffer Overflow:** If a subscriber is slow to process incoming messages, Redis buffers unconsumed messages in the subscriber's client output buffer in RAM. Once it breaches `client-output-buffer-limit pubsub`, **Redis forcibly terminates the connection**.

---

## 3. Legitimate Production Use Cases for Pub/Sub

* **Local L1 Cache Invalidation Broadcast:**
  When Microservice Instance A updates a user record, it publishes `INVALIDATE user:100` to all other running Spring Boot instances. Each instance evicts the key from its local Caffeine/heap cache. If an instance temporarily drops offline and misses the signal, its local cache TTL will clean it up anyway.
* **Ephemeral Real-Time Chat & Presence:**
  Broadcasting typing indicators (`user_123 is typing...`) or user online/offline status updates to WebSocket gateway pods.

---

## 4. Pub/Sub vs. Redis Streams vs. Message Brokers

```
┌───────────────────┬──────────────────────┬──────────────────────┬───────────────────────────┐
│ Dimension         │ Redis Pub/Sub        │ Redis Streams        │ Apache Kafka              │
├───────────────────┼──────────────────────┼──────────────────────┼───────────────────────────┤
│ Persistence       │ None (RAM only)      │ Yes (RDB/AOF)        │ Yes (Persistent Commit Log)│
│ Replayability     │ Impossible           │ Yes (by ID/offset)   │ Yes (by Partition Offset) │
│ Consumer Groups   │ None (Pure Fan-out)  │ Yes (PEL & XACK)     │ Yes (Distributed scaling) │
│ Cost at Scale     │ Negligible           │ High (All in RAM)    │ Low (Tiered NVMe / S3)    │
│ Delivery Guarantee│ At-most-once (best)  │ At-least-once        │ At-least-once             │
└───────────────────┴──────────────────────┴──────────────────────┴───────────────────────────┘
```
