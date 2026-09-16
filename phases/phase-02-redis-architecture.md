# Phase 2: Redis Architecture & Threading Model

---

## 1. The Bottleneck Hierarchy: What Actually Limits Redis?

Candidates often assume CPU is the bottleneck. In 90% of production workloads, that is false:

```
┌─────────────────────────────────────────────────────────────┐
│ 1. Network Bandwidth & Latency (Most Common Bottleneck)     │  <-- 1Gbps / 10Gbps NIC saturation, RTT
├─────────────────────────────────────────────────────────────┤
│ 2. Memory Capacity & Bandwidth                             │  <-- RAM limit, memory bus bandwidth
├─────────────────────────────────────────────────────────────┤
│ 3. CPU (Rarely the bottleneck, EXCEPT on O(N) commands)     │  <-- KEYS, HGETALL on 100k items, Lua loops
└─────────────────────────────────────────────────────────────┘
```

* **Network I/O:** Reading bytes off the socket and writing serialized RESP (REdis Serialization Protocol) responses back to the socket consumes significant CPU time.
* **Memory:** Redis is constrained by total RAM and memory bus bandwidth.
* **CPU:** A standard Redis instance usually runs at $< 30\%$ CPU utilization unless an engineer executes an $O(N)$ command (like `KEYS *`) that blocks the single execution thread.

---

## 2. The Request/Response Lifecycle: Where Latency Lives

When an application issues `redisTemplate.opsForValue().get("user:100")`, the time spent is broken down as follows:

```
[Client App] ──(1) Serialization──> 
             ──(2) Client Socket Buffer──> 
             ──(3) Network RTT (0.5ms - 2.0ms)──> 
             ──(4) Redis TCP Recv Buffer──> 
             ──(5) Event Loop: Read & Parse RESP──> 
             ──(6) Command Execution in RAM (< 5µs)──> 
             ──(7) Format RESP into Client Output Buffer──> 
             ──(8) Network RTT (0.5ms - 2.0ms)──> 
             ──(9) Client Deserialization──> [Client App]
```

#### Latency Analysis:
* **Hops 1, 2, 8, 9 (Client + Network):** Take **95% to 99%** of the total wall-clock latency (typically $0.5\text{ ms} - 2\text{ ms}$ in an AWS VPC).
* **Hop 6 (Redis Command Execution):** Takes **$< 5\text{ microseconds}$** for an $O(1)$ lookup.
* **Conclusion:** Tuning Redis command execution is pointless if your client-to-Redis network topology is poorly designed (e.g., cross-AZ traffic, missing connection pools, or sequential un-pipelined calls).

---

## 3. The Redis Event Loop & Non-Blocking I/O

Redis implements its own minimal event library called `ae.c` (A Simple Event-Driven Library):

```
                        OS Kernel (epoll / kqueue)
                                  │
                  ┌───────────────┴───────────────┐
                  ▼                               ▼
          Socket 4 (Ready)                Socket 12 (Ready)
                  │                               │
                  └───────────────┬───────────────┘
                                  ▼
                         [ae.c Event Loop]
                                  │
                                  ├─► Read Socket 4 into Query Buffer
                                  ├─► Parse RESP Protocol
                                  ├─► Execute: HSET user:4 name "Alice" (RAM)
                                  ├─► Write Response to Client 4 Output Buffer
                                  │
                                  ├─► Read Socket 12 into Query Buffer
                                  ├─► Parse RESP Protocol
                                  ├─► Execute: GET user:12 (RAM)
                                  └─► Write Response to Client 12 Output Buffer
```

Because command execution occurs sequentially in memory, **Redis requires zero mutexes or locks around its internal dictionaries**.

---

## 4. Redis 6+ Multi-Threaded I/O vs. Execution

> **The Interview Trap:** *"Redis 6 became multi-threaded, so it can now execute commands concurrently on multiple cores."*  
> **The Truth:** **FALSE.** Command execution remains strictly single-threaded.

#### What Redis 6+ Actually Offloaded to Worker Threads:
1. **Reading from the socket & parsing the RESP command buffer.**
2. **Formatting and writing the RESP response buffer back to the socket.**

```
Client Sockets ──► [I/O Thread 1] ──► Parse Command ──┐
Client Sockets ──► [I/O Thread 2] ──► Parse Command ──┼──► [MAIN THREAD] 
Client Sockets ──► [I/O Thread 3] ──► Parse Command ──┘    (Executes Commands
                                                            Atomically in RAM)
                                                                 │
Client Sockets ◄── [I/O Thread 1] ◄── Write Sockets ◄────────────┤
Client Sockets ◄── [I/O Thread 2] ◄── Write Sockets ◄────────────┤
Client Sockets ◄── [I/O Thread 3] ◄── Write Sockets ◄────────────┘
```

#### Why it Was Designed This Way:
* Network socket I/O (system calls `read()`, `write()`, and SSL/TLS encryption processing) accounted for up to 50% of the CPU time under heavy throughput.
* Offloading socket reading and writing to background I/O threads gave Redis a **$2\times$ to $2.5\times$ throughput increase**.
* Leaving the core command execution on the **single Main Thread** preserved Redis's greatest advantage: **simple, lock-free, race-condition-free atomic execution**.

---

## 5. SDE-2 Interview Scenarios & Diagnostics

### Scenario: Redis CPU is pinned at 100%, and all API endpoints are timing out.
1. **Root Cause:** An $O(N)$ blocking command (e.g., `KEYS *`, `SMEMBERS`/`HGETALL` on a key with 500k elements) or an unoptimized/infinite Lua script is executing on the main thread.
2. **Why All Endpoints Time Out (Head-of-Line Blocking):** Because command execution is strictly single-threaded, all incoming network packets from other connections sit queued in their respective OS TCP receive buffers waiting for the single thread to finish the blocking command.
3. **Diagnostic Command:** `SLOWLOG GET 10` (or `redis-cli --bigkeys`). **Never run `MONITOR`** on a stressed production cluster, as printing every received command to stdout streams can cause an additional 50%+ throughput degradation and exhaust output buffers.
