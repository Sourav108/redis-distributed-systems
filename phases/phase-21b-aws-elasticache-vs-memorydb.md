# Phase 21b: Managed Redis in AWS: ElastiCache vs. Amazon MemoryDB

---

## 1. Architectural Comparison: ElastiCache vs. MemoryDB

As a backend engineer working on AWS (and preparing for AWS Developer Associate / Solutions Architect), understanding this distinction is a major senior interview differentiator:

```
┌───────────────────────────┬───────────────────────────────────┬────────────────────────────────────────┐
│ Dimension                 │ AWS ElastiCache for Redis         │ Amazon MemoryDB for Redis              │
├───────────────────────────┼───────────────────────────────────┼────────────────────────────────────────┤
│ Primary Role              │ Distributed In-Memory Cache       │ **Primary Transactional Database**     │
├───────────────────────────┼───────────────────────────────────┼────────────────────────────────────────┤
│ Write Durability          │ In-Memory + Async replication     │ **Multi-AZ Transaction Log**           │
│                           │ (Data loss possible on failover)  │ (Synchronous write to durable log)     │
├───────────────────────────┼───────────────────────────────────┼────────────────────────────────────────┤
│ RPO (Recovery Point Obj)  │ RPO > 0 (Small data loss window)  │ **RPO = 0** (Zero data loss guarantee) │
├───────────────────────────┼───────────────────────────────────┼────────────────────────────────────────┤
│ Write Latency             │ Sub-millisecond ($< 1\text{ms}$)  │ Low single-digit ms ($2-4\text{ms}$)   │
│                           │                                   │ due to multi-AZ transaction log flush  │
├───────────────────────────┼───────────────────────────────────┼────────────────────────────────────────┤
│ Read Latency              │ Sub-millisecond ($< 1\text{ms}$)  │ Sub-millisecond ($< 1\text{ms}$)       │
├───────────────────────────┼───────────────────────────────────┼────────────────────────────────────────┤
│ Cost                      │ Standard in-memory node pricing   │ Higher (Node cost + write volume I/O)  │
├───────────────────────────┼───────────────────────────────────┼────────────────────────────────────────┤
│ Data Recovery             │ Loads snapshot from S3 (Minutes)  │ Instant replay from transaction log    │
└───────────────────────────┴───────────────────────────────────┴────────────────────────────────────────┘
```

---

## 2. How Amazon MemoryDB Achieves Zero Data Loss (RPO = 0)

In AWS ElastiCache:
1. Client writes to Primary.
2. Primary writes to RAM and returns `OK`.
3. Primary asynchronously streams bytes to Read Replicas.
4. *Failure Mode:* If Primary dies before bytes reach the replica, committed writes are **lost** upon failover.

In Amazon MemoryDB:
1. Client writes to Primary.
2. Primary executes command and writes the transaction into a **Multi-AZ Distributed Transaction Log** (persisted across multiple availability zones synchronously).
3. Once the transaction log confirms persistence, the Primary acknowledges `OK` to the client.
4. Replicas read from the transaction log.
5. *Failure Mode:* If Primary dies, any replica can replay the transaction log up to the exact last committed write. **Zero data is lost (RPO = 0)**.

```
Client ──► (1) Write Command ──► [ Primary Node ]
                                        │
                                        ▼ (2) Synchronous Flush
                          ┌───────────────────────────┐
                          │   Multi-AZ Distributed    │ ◄── Committed across 3 AZs
                          │      Transaction Log      │
                          └─────────────┬─────────────┘
                                        │
                      ┌─────────────────┴─────────────────┐
                      ▼                                   ▼
             [ Read Replica AZ-1 ]               [ Read Replica AZ-2 ]
```

---

## 3. What Backend Engineers Are Still Responsible For

Even when running on a fully managed service like AWS ElastiCache or MemoryDB:

1. **Client Driver Configuration:**
   * Configuring Lettuce Netty event loops and proper timeout limits ($\le 50\text{ms}$).
   * Enabling smart client topology refresh:
     ```java
     ClusterTopologyRefreshOptions topologyRefreshOptions = ClusterTopologyRefreshOptions.builder()
         .enableAllAdaptiveRefreshTriggers()
         .enablePeriodicRefresh(Duration.ofMinutes(10))
         .build();
     ```
2. **Key Design & Hash Slot Distribution:**
   * Ensuring keys do not create hot spots on a single shard.
   * Using `{...}` hash tags properly without collapsing the cluster.
3. **Big Key Avoidance:**
   * AWS cannot prevent you from storing a 500MB JSON string or running `KEYS *` on the main thread.
4. **Connection Pool Management:**
   * Sizing client-side connections so microservice auto-scaling does not exhaust `maxclients`.
