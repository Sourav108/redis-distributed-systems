# Phase 21: Production Operations & Capacity Sizing

---

## 1. Production Monitoring & Critical Metrics

When building alerts in Prometheus / Datadog / CloudWatch, monitor these metrics:

```
┌────────────────────────────────┬───────────────────────────┬────────────────────────────────────────┐
│ Metric / Alert                 │ Healthy Baseline          │ Production Hazard Threshold            │
├────────────────────────────────┼───────────────────────────┼────────────────────────────────────────┤
│ CPU Utilization                │ < 40%                     │ > 70% (Main thread latency bottleneck) │
├────────────────────────────────┼───────────────────────────┼────────────────────────────────────────┤
│ Memory Utilization             │ < 75%                     │ > 85% (COW memory exhaustion risk)     │
├────────────────────────────────┼───────────────────────────┼────────────────────────────────────────┤
│ Cache Hit Ratio                │ > 85%                     │ < 70% (Downstream DB starvation)       │
├────────────────────────────────┼───────────────────────────┼────────────────────────────────────────┤
│ Eviction Rate (evicted_keys)   │ 0/sec                     │ > 50/sec (Legitimate cache evicted)    │
├────────────────────────────────┼───────────────────────────┼────────────────────────────────────────┤
│ Blocked Clients                │ 0                         │ > 10 (Connections stuck on BLPOP)      │
├────────────────────────────────┼───────────────────────────┼────────────────────────────────────────┤
│ Replication Lag                │ < 100 bytes               │ > 10 MB (Desync risk / Full sync loop) │
├────────────────────────────────┼───────────────────────────┼────────────────────────────────────────┤
│ mem_fragmentation_ratio        │ 1.0 - 1.2                 │ > 1.5 (Severe memory waste in Jemalloc)│
└────────────────────────────────┴───────────────────────────┴────────────────────────────────────────┘
```

---

## 2. Capacity Planning: The Back-of-the-Envelope Formula

Interviewers love asking: *"How much RAM and which node types do we need for 50 million active sessions?"*

### The Senior Estimation Formula:
$$\text{Total RAM} = \text{Key Count} \times \left( \text{Key Size} + \text{Value Size} + \text{Metadata Overhead} \right) \times \text{Headroom Buffer} \times \text{Replication Factor}$$

* **Metadata Overhead per Key:** $\approx 48 - 56\text{ bytes}$ (16-byte `redisObject` + 24-byte `dictEntry` + jemalloc alignment).
* **Headroom Buffer ($1.4\times - 1.5\times$):** Reserve 30% to 50% headroom for Linux Copy-on-Write (`BGSAVE`), memory fragmentation, active defragmentation, and client output buffers.

### Concrete Production Sizing Walkthrough:
* **Requirement:** 50,000,000 active user sessions.
* **Key Format:** `session:{uuid}` $\approx 44\text{ bytes}$.
* **Value Format:** JSON attributes $\approx 500\text{ bytes}$.
* **Per-Record Total:** $44 + 500 + 56\text{ (overhead)} = \mathbf{600\text{ bytes}}$.

$$\text{Raw Data Footprint} = 50{,}000{,}000 \times 600\text{ bytes} \approx \mathbf{30\text{ GB}}$$
$$\text{Provisioned RAM (with 1.4x Headroom)} = 30\text{ GB} \times 1.4 \approx \mathbf{42\text{ GB}}$$

* **Cluster Topology:** 3 Shards (each with 1 Primary + 1 Replica across 3 AZs).
* **Per-Shard Primary RAM:** $\frac{42\text{ GB}}{3} = \mathbf{14\text{ GB}}$.
* **Hardware / Instance Selection:** AWS `cache.r6g.xlarge` (26.32 GB RAM per node) provides comfortable headroom for snapshotting and future growth.

---

## 3. The 2:00 AM Incident Drill: "Memory Reached 95%"

### Step-by-Step Triage:
1. **Command 1: `INFO memory`**  
   Check `used_memory_rss` vs `used_memory` and `mem_fragmentation_ratio`. Inspect `evicted_keys`. If evictions are climbing, legitimate cache keys are being purged.
2. **Command 2: `redis-cli --bigkeys`**  
   Identifies whether the memory spike is caused by a few colossal keys (Big Keys) or millions of unexpired small keys.
3. **Command 3: `CLIENT LIST`**  
   Verify that client output buffers (`omem`) are not ballooning due to a slow subscriber or large unconsumed pipeline.
4. **Immediate Remediation:**  
   * **NEVER run `DEL big_key`!** Deleting a 15 GB key on the main thread will freeze Redis for 5 to 15 seconds, taking down the cluster.
   * **Execute `UNLINK big_key`**. `UNLINK` removes the key from the dictionary in $O(1)$ time and asynchronously reclaims physical memory pages in a background thread.
