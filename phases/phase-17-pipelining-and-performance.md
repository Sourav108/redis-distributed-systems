# Phase 17: Pipelining, Batching & Client-Side Caching

---

## 1. Network RTT Latency Economics

Consider an AWS VPC where latency between an application EC2 instance and Redis is $1.0\text{ ms}$:

```
Sequential Execution (4 Individual GET Calls):

App ──► GET key1 ──(1.0ms RTT)──► Redis (2µs) ──► App  [1.002 ms]
App ──► GET key2 ──(1.0ms RTT)──► Redis (2µs) ──► App  [1.002 ms]
App ──► GET key3 ──(1.0ms RTT)──► Redis (2µs) ──► App  [1.002 ms]
App ──► GET key4 ──(1.0ms RTT)──► Redis (2µs) ──► App  [1.002 ms]
──────────────────────────────────────────────────────────────────
Total Latency: ~4.01 ms | Total Redis CPU execution time: 8 µs (<0.2%)
```
* The application spends **$99.8\%$ of its wall-clock time waiting for TCP packets to cross the network wire**.

---

## 2. Pipelining: Batching at the Network Layer

Pipelining allows a client to write multiple commands to its local TCP socket buffer **without waiting for replies**, and read all responses back in a single batch:

```
Pipelined Execution (4 GET Calls in 1 Batch):

App ──► [ GET k1 | GET k2 | GET k3 | GET k4 ] ──(1.0ms RTT)──► Redis
                                                                   │
                                                      Executes all 4 (8µs)
                                                                   │
App ◄── [ Res 1  | Res 2  | Res 3  | Res 4  ] ◄──(1.0ms RTT)──────┘
──────────────────────────────────────────────────────────────────
Total Latency: ~1.01 ms  (A 4x speedup!)
```

### Pipelining vs. `MULTI`/`EXEC` vs. `MGET`/`MSET`

```
┌───────────────┬───────────────────────────────┬──────────────────┬────────────────────────┐
│ Mechanism     │ What it is                    │ Is it Atomic?    │ Interleaving Possible? │
├───────────────┼───────────────────────────────┼──────────────────┼────────────────────────┤
│ MGET / MSET   │ Single native Redis command   │ **YES**          │ **NO** (Atomic)        │
├───────────────┼───────────────────────────────┼──────────────────┼────────────────────────┤
│ Pipelining    │ Client-side network batching  │ **NO**           │ **YES** (Other clients │
│               │ of multiple commands          │                  │ can execute between)   │
├───────────────┼───────────────────────────────┼──────────────────┼────────────────────────┤
│ MULTI / EXEC  │ Server-side queued transaction│ **YES** (Isolated│ **NO** (No command can │
│               │ block                         │ execution)       │ interleave)            │
└───────────────┴───────────────────────────────┴──────────────────┴────────────────────────┘
```

> **The Pipelining Memory Trap:** Never pipeline 500,000 commands in a single batch! Redis must buffer all 500,000 responses in the client's output buffer in RAM before sending them back. A massive pipeline can blow up Redis RAM (`client-output-buffer-limit`). **Always chunk pipelines into batches of 500 to 1,000 commands**.

---

## 3. Client-Side Caching: RESP3 Tracking (Redis 6+)

What if we could read hot data with **$0\text{ ms}$ network latency**?

```
                    [ Java App Instance ]
                    ┌───────────────────┐
                    │  Caffeine (RAM)   │ ◄─── (1) Instant read: 0ms!
                    └───────────────────┘
                              ▲
                              │ (2) RESP3 Invalidation Message:
                              │     "Key user:100 has been updated!"
                              │
                      [ Redis Server ]
```

* **How it works:**
  1. The Java application caches the value in local heap memory (e.g., Caffeine cache).
  2. The application turns on tracking: `CLIENT TRACKING on`.
  3. Redis remembers that this client connection read `user:100`.
  4. When *any other client* mutates `user:100`, Redis pushes an asynchronous **Invalidation Message** down the connection to the Java app.
  5. The Java app evicts the key from its local Caffeine cache.
* **Benefit:** Hot keys achieve **millions of reads per second at $0\text{ ms}$ latency** with guaranteed eventual cache coherency.

---

## 4. Production Performance Diagnostics

```
┌─────────────────────┬────────────────────────────────────────────────────────────────────────┐
│ Command / Tool      │ Production Diagnosis & Action                                          │
├─────────────────────┼────────────────────────────────────────────────────────────────────────┤
│ redis-benchmark     │ Tests hardware limits:                                                 │
│                     │ redis-benchmark -h host -p 6379 -c 50 -n 100000 -P 16 -q               │
├─────────────────────┼────────────────────────────────────────────────────────────────────────┤
│ SLOWLOG GET 10      │ Lists commands that took longer than slowlog-log-slower-than.           │
├─────────────────────┼────────────────────────────────────────────────────────────────────────┤
│ LATENCY DOCTOR      │ Analyzes Redis internal latency engine and outputs human-readable      │
│                     │ diagnostics on fork overhead, slow commands, and I/O bottlenecks.      │
├─────────────────────┼────────────────────────────────────────────────────────────────────────┤
│ INFO commandstats   │ Shows calls, total_time, and avg time_per_call per command.            │
└─────────────────────┴────────────────────────────────────────────────────────────────────────┘
```
