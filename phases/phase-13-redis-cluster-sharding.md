# Phase 13: Redis Cluster & Sharding

---

## 1. The Core Sharding Math: 16,384 Hash Slots

Redis Cluster does not use consistent hashing. Instead, the keyspace is partitioned into **exactly 16,384 Hash Slots**:

$$\text{Slot} = \text{CRC16}(\text{key}) \pmod{16384}$$

```
┌───────────────────────────┬───────────────────────────┬───────────────────────────┐
│     Master Node A         │     Master Node B         │     Master Node C         │
│  Slots: 0 ──► 5,460       │  Slots: 5,461 ──► 10,922  │  Slots: 10,923 ──► 16,383 │
│  (Holds ~1/3 of keys)     │  (Holds ~1/3 of keys)     │  (Holds ~1/3 of keys)     │
└─────────────┬─────────────┴─────────────┬─────────────┴─────────────┬─────────────┘
              │                           │                           │
          [Replica A]                 [Replica B]                 [Replica C]
```

### Why Exactly 16,384 ($2^{14}$) Slots and Not 65,536 ($2^{16}$)?
Interviewers love asking this subtle architectural question:
1. **Heartbeat Packet Overhead (Gossip):** Every node continuously sends heartbeat PING/PONG packets to peers. Each packet contains the node’s slot configuration as a **bitmap**.
   * At 16,384 slots: Bitmap size is $\frac{16384}{8\text{ bits}} = \mathbf{2\text{ KB}}$.
   * At 65,536 slots: Bitmap size would be $\mathbf{8\text{ KB}}$, creating excessive network overhead for gossip messages.
2. **Cluster Scale Limits:** Redis Cluster is designed for up to ~1,000 master nodes. 16,384 slots gives an average of ~16 slots per node in a 1,000-node cluster, providing ample distribution granularity.

---

## 2. Client Routing: Smart Clients, `MOVED`, and `ASK`

Redis Cluster operates **without a central load balancer or proxy**. Clients talk directly to nodes.

```
                  ┌───────────────────────────────────────────────┐
                  │          Smart Client (e.g., Lettuce)         │
                  │   Cached Slot Map: [0-5460 -> Node A, ...]    │
                  └───────────────────────┬───────────────────────┘
                                          │
                                 GET user:profile:42
                               (CRC16 maps to Slot 300)
                                          │
                                          ▼
                                   [ Master Node A ]
```

### What Happens When Slots Move? (Resharding)

```
┌──────────────────────────────────────┬──────────────────────────────────────┐
│ MOVED Redirection (Permanent)        │ ASK Redirection (Ephemeral)          │
├──────────────────────────────────────┼──────────────────────────────────────┤
│ Occurs when:                         │ Occurs when:                         │
│ • Slot migration is complete, but    │ • Slot is **in the middle of being   │
│   client's local cache is stale.     │   migrated** from Node A to Node B.  │
├──────────────────────────────────────┼──────────────────────────────────────┤
│ Protocol Response:                   │ Protocol Response:                   │
│ -MOVED 300 10.0.0.2:6379             │ -ASK 300 10.0.0.2:6379               │
├──────────────────────────────────────┼──────────────────────────────────────┤
│ Client Action:                       │ Client Action:                       │
│ 1. Updates its local slot routing    │ 1. Sends ASKING command to Node B    │
│    table: Slot 300 -> Node B         │ 2. Sends the query to Node B         │
│ 2. Retries command on Node B.        │ 3. **Does NOT update local cache**   │
│                                      │    (future reads still go to Node A) │
└──────────────────────────────────────┴──────────────────────────────────────┘
```

---

## 3. Multi-Key Limitation & The Hash Tag `{...}` Solution

In Redis Cluster, commands spanning multiple keys (`MGET`, `MSET`, `SUNION`, Lua scripts, transactions) require that **all keys map to the exact same hash slot**.
If they don't, Redis returns:
```text
(error) CROSSSLOT Keys in request don't hash to the same slot
```

### The Solution: Hash Tags `{...}`
If a key contains `{...}`, Redis calculates the CRC16 hash **only on the string inside the curly braces**:

```text
user:{1000}:profile   ──► CRC16("1000") % 16384  ──► Slot 7421 (Node B)
user:{1000}:orders    ──► CRC16("1000") % 16384  ──► Slot 7421 (Node B)
user:{1000}:cart      ──► CRC16("1000") % 16384  ──► Slot 7421 (Node B)
```
Because all three keys share `{1000}`, they are **guaranteed to land on the exact same hash slot and node**. You can run atomic multi-key transactions and Lua scripts on them safely.

---

## 4. The Production Landmine: `cluster-require-full-coverage`

* By default in older Redis versions:
  ```text
  cluster-require-full-coverage yes
  ```
* **What this means:** If a single shard (e.g., Master Node C and its replica) crashes, slots 10,923 to 16,383 become unavailable.
* If `cluster-require-full-coverage` is set to `yes`, **REDIS CLUSTER SHUTS DOWN WRITES FOR ALL 16,384 SLOTS!** The entire cluster stops serving traffic, even for the healthy 66% of nodes.
* **Production Standard:** **Always set `cluster-require-full-coverage no`**. This ensures the surviving shards continue serving their slots normally.
