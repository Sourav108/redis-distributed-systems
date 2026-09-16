# Phase 11: Redis Persistence

---

## 1. RDB (Redis Database): Point-in-Time Snapshots

RDB generates a compact, single-file binary representation of the entire dataset at a point in time (e.g., `dump.rdb`).

### `SAVE` vs. `BGSAVE`:
* **`SAVE` (Synchronous):** Executes on the main thread. **Completely freezes Redis** until the snapshot completes. Never use in production.
* **`BGSAVE` (Asynchronous):** Redis invokes the Linux `fork()` system call to spawn a child process that writes the RDB file to disk while the parent continues serving traffic.

```
[Redis Parent Process] (20 GB RAM)
          │
          ├─── 1. fork() System Call ──► Creates [Child Process]
          │                                      │
          │                                      ▼
          │                            Writes data to temp.rdb
          │                                      │
          │                                      ▼
          │                            Atomic rename to dump.rdb
          │                                      │
          │◄─── 2. SIGCHLD Signal (Done) ────────┘
```

---

## 2. Linux Copy-on-Write (COW) Internals & Memory Surges

Interviewers will test you on how `BGSAVE` reads memory without freezing the parent:
1. When `fork()` is called, Linux does **not** duplicate 20 GB of RAM. It duplicates the **Page Table** (pointers to 4KB memory pages). This takes only a few milliseconds.
2. The memory pages are marked as **Read-Only**.
3. **If a client writes to a key while the child is snapshotting:**
   * The OS CPU triggers a **Page Fault**.
   * The OS kernel duplicates that specific **4 KB memory page**.
   * The Parent process modifies the new page; the Child process continues reading the original unmodified page.

```
Parent Page Table               Physical RAM (4KB Pages)               Child Page Table
   [Page 1] ────────────────────────► [ Page 1 ] ◄──────────────────────── [Page 1]
   [Page 2] ────────────────────────► [ Page 2 ] ◄──────────────────────── [Page 2]
   [Page 3 (Client Writes)] ──┐                                            [Page 3]
                              ▼                                                │
                       [New Page 3'] ◄── (Parent writes here)                  │
                                                                               │
                                      [Original Page 3] ◄──────────────────────┘
                                      (Child reads snapshot here)
```

> **The Major Production Hazard:**
> If your application is write-heavy during `BGSAVE`, Copy-on-Write forces Linux to duplicate millions of pages. **Redis memory usage can surge by 50% to 100%!** If the host runs out of physical RAM, the Linux OOM Killer will kill the Redis process (`Exit Code 137`).
> *Mandatory Linux config:* `sysctl vm.overcommit_memory=1` (allows memory overcommit without immediate kernel rejections).
> *Sizing Rule:* Never set `maxmemory` above **$50\% - 65\%$ of host RAM** if snapshotting on Primary.

---

## 3. AOF (Append-Only File): Command-Level Logging

AOF logs every state-changing command received by the server in standard RESP protocol format.

### The `appendfsync` Trade-Off Matrix:
```
┌───────────────────┬──────────────────────┬──────────────────────┬───────────────────────────┐
│ appendfsync Mode  │ Performance / Latency│ Durability Guarantee │ Max Data Loss On Crash    │
├───────────────────┼──────────────────────┼──────────────────────┼───────────────────────────┤
│ always            │ Slowest (Disk speed; │ Extreme durability;  │ At most current command   │
│                   │ degrades to ~2k QPS) │ every write fsynced. │ (Almost 0).               │
├───────────────────┼──────────────────────┼──────────────────────┼───────────────────────────┤
│ everysec          │ High (~100k QPS;     │ Strong; background   │ Up to **1 to 2 seconds**  │
│ (Production Norm) │ near in-memory speed)│ thread fsyncs at 1Hz │ of un-flushed writes.     │
├───────────────────┼──────────────────────┼──────────────────────┼───────────────────────────┤
│ no                │ Maximum              │ Weak; OS decides     │ Up to **30+ seconds**     │
│                   │ (Relies on OS flush) │ when to flush.       │ (Standard OS flush cycle).│
└───────────────────┴──────────────────────┴──────────────────────┴───────────────────────────┘
```

### AOF Rewrite (`BGREWRITEAOF`):
Compacts history: 1,000,000 sequential `INCR counter` commands are compacted into a single `SET counter 1000000`.

---

## 4. Hybrid Persistence (`aof-use-rdb-preamble yes`)

* **The Problem:** Pure RDB has high data loss (minutes). Pure AOF has slow reboot times (replaying 20 GB of text commands takes 20+ minutes).
* **The Hybrid Solution:** During an AOF rewrite, Redis writes the existing state as a **compact binary RDB preamble** at the start of the file, and appends newly arrived commands as **text AOF logs at the tail**.

```
┌───────────────────────────────────────────────┬──────────────────────────────────────────┐
│             [ RDB Preamble ]                  │             [ AOF Tail ]                 │
│        Compact Binary Snapshot Data           │      Incremental RESP Commands Log       │
│  (Loads into RAM in seconds on restart)       │  (Fills the gap between snapshot & now)  │
└───────────────────────────────────────────────┴──────────────────────────────────────────┘
```

---

## 5. Persistence Comparison Matrix

| Dimension | **Pure RDB** | **Pure AOF (`everysec`)** | **Hybrid (`aof-use-rdb-preamble`)** |
| :--- | :--- | :--- | :--- |
| **Data Loss Window** | 5 to 15 minutes | 1 to 2 seconds | 1 to 2 seconds |
| **Recovery Time (RTO)** | Fast (Seconds to minutes) | Slow (Re-executes commands sequentially) | Fast (RDB speed for 99% of data) |
| **File Size** | Very compact | Large (even with rewriting) | Compact |
| **Production Use Case** | Cold disaster backups to S3 | High-durability auditing | **Industry Standard Default** |
