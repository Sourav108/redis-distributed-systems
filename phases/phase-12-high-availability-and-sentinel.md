# Phase 12: High Availability & Sentinel

---

## 1. The Critical Interview Distinction: Sentinel vs. Cluster

> **The #1 Interview Confusion:**
> Candidates often say: *"We use Redis Sentinel to horizontally scale our writes across multiple nodes."*  
> **The Truth:** **Sentinel does NOT shard data or scale writes.** Sentinel provides **Automated High Availability and Failover** for a single-primary architecture. Horizontal sharding is the job of **Redis Cluster** (Phase 13).

---

## 2. Redis Replication Internals: Master-Replica Sync

Replication in Redis is **asynchronous** by default:
1. Client writes to Master.
2. Master commits write to RAM and returns `+OK` to Client.
3. Master asynchronously propagates the command stream to Replicas.

```
Client ──► (1) SET key val ──► [ Master ] ──► (2) Return +OK to Client
                                    │
                                    └─── (3) Async Stream ──► [ Replica 1 ]
                                    └─── (3) Async Stream ──► [ Replica 2 ]
```

### Full Sync vs. Partial Sync (PSYNC)

```
┌──────────────────────────────────────┬──────────────────────────────────────┐
│ Full Resynchronization               │ Partial Resynchronization (PSYNC)    │
├──────────────────────────────────────┼──────────────────────────────────────┤
│ Occurs when:                         │ Occurs when:                         │
│ • A replica connects for first time  │ • A replica reconnects after brief   │
│ • Replica offset is outside backlog  │   network glitch (< a few seconds)   │
├──────────────────────────────────────┼──────────────────────────────────────┤
│ Mechanics:                           │ Mechanics:                           │
│ 1. Master forks & generates RDB file │ 1. Replica reconnects sending:       │
│ 2. Master streams RDB file to Replica│    PSYNC <master_repl_id> <offset>   │
│ 3. Replica clears old RAM, loads RDB │ 2. Master checks replication backlog │
│ 4. Master streams write buffer delta │    circular ring buffer              │
│    accumulated during snapshotting   │ 3. Master streams only missing delta │
└──────────────────────────────────────┴──────────────────────────────────────┘
```

> **Key Config:** `repl-backlog-size` (default 1MB). In high-write production setups, size this to at least $64\text{ MB} - 256\text{ MB}$. If a network glitch lasts 5 seconds and write volume exceeds 1MB, Redis falls back to an expensive Full Sync (forking and dumping RDB), which can spike latency across the cluster.

---

## 3. Redis Sentinel: Monitoring & Automatic Failover

Sentinel is a distributed monitoring system running as a set of standalone processes (typically 3 or 5 instances across different availability zones):

```
                        [ Sentinel 1 ] ── [ Sentinel 2 ]
                              \               /
                               \             /
                                [ Sentinel 3 ]
                                      │
               ┌──────────────────────┴──────────────────────┐
               ▼                                             ▼
          [ MASTER ]                                    [ REPLICA ]
         (Active Writes)                               (Read Only)
```

### The Failover State Machine:
1. **`SDOWN` (Subjective Down):** A single Sentinel node cannot reach the Master via `PING` for `down-after-milliseconds` (e.g., 30s).
2. **`ODOWN` (Objective Down):** The Sentinel asks peer Sentinels: `SENTINEL is-master-down-by-addr`. If $\ge$ `quorum` (e.g., 2 out of 3) agree the master is down, it transitions to `ODOWN`.
3. **Leader Election:** Sentinels run a **Raft-like consensus protocol** to elect one Sentinel as the Leader. Electing a leader requires a **strict majority of all configured Sentinels ($N/2 + 1$)**.
4. **Replica Selection:** The Sentinel Leader selects the best replica using this deterministic priority hierarchy:
   $$\text{Lowest } \texttt{replica-priority} \longrightarrow \text{Highest Replication Offset (Most up-to-date)} \longrightarrow \text{Smallest Run ID}$$
5. **Promotion:**
   * Leader sends `REPLICAOF NO ONE` to the chosen replica (promoting it to Primary).
   * Sends `REPLICAOF <new_master_ip>` to all other replicas.
   * Notifies clients via Pub/Sub channel `+switch-master`.

---

## 4. The Split-Brain Disaster & Prevention

What happens when a network partition cuts the cluster into two?

```
[ Partition 1 (Minority) ]                 [ Partition 2 (Majority) ]
     [ OLD MASTER ]                             [ REPLICA 1 ] ── promoted to ──► [ NEW MASTER ]
          │                                           │
  Client A writes here!                      Sentinels (2 of 3)
                                             promote Replica to New Master
```

* **The Disaster:**
  1. Network partition isolates Old Master with Client A.
  2. The majority partition has 2 Sentinels; they declare Old Master down and promote Replica 1 to New Master.
  3. Client A continues writing to Old Master.
  4. When the network heals, Old Master is demoted to a Replica. **It immediately wipes its RAM and resyncs with New Master.**
  5. **All writes accepted by Old Master during the partition are permanently lost!**

### The SDE-2 Defense (Configuration):
```text
min-replicas-to-write 1
min-replicas-max-lag 10
```
* If the Master is not acknowledged by at least **1 replica** within **10 seconds**, the Master **stops accepting writes** and returns an error to Client A. This stops isolated masters from accepting phantom writes during a partition.
