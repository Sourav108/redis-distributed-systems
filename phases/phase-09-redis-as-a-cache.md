# Phase 9: Redis as a Distributed Cache

---

## 1. The 4 Cache Architecture Patterns

```
┌─────────────────┬──────────────────────────────────┬─────────────────────────────────────────┐
│ Pattern         │ Read Flow                        │ Write Flow                              │
├─────────────────┼──────────────────────────────────┼─────────────────────────────────────────┤
│ Cache-Aside     │ App reads Cache. On miss:        │ App writes to DB, then deletes (evicts) │
│ (Most Common)   │ reads DB, writes to Cache.       │ the cache entry.                        │
├─────────────────┼──────────────────────────────────┼─────────────────────────────────────────┤
│ Read-Through    │ App reads Cache Provider only.   │ Same as Cache-Aside or Write-Through.   │
│                 │ Cache library loads from DB.     │                                         │
├─────────────────┼──────────────────────────────────┼─────────────────────────────────────────┤
│ Write-Through   │ App reads Cache.                 │ App writes to Cache. Cache library      │
│                 │                                  │ writes synchronously to DB before return│
├─────────────────┼──────────────────────────────────┼─────────────────────────────────────────┤
│ Write-Behind    │ App reads Cache.                 │ App writes to Cache. Cache writes       │
│ (Write-Back)    │                                  │ asynchronously in batches to DB.        │
└─────────────────┴──────────────────────────────────┴─────────────────────────────────────────┘
```

> **Trade-off with Write-Behind:** Delivers extreme write throughput (absorbs traffic spikes like page views), but **risks data loss** if Redis crashes before dirty cache pages flush to the database.

---

## 2. The Great Invalidation Dilemma

Interviewers constantly drill candidates on this: *"When data changes in the database, do you update the cache or delete it?"*

### Why You Should DELETE (Evict) the Cache, Not Update It:
1. **Lazy Evaluation:** If a record is updated 100 times before being read once, updating the cache causes 99 wasted writes.
2. **Concurrent Write Race Condition:**
   ```
   Thread A writes DB value = X
   Thread B writes DB value = Y (later update)
   Thread B updates Cache value = Y
   Thread A updates Cache value = X (delayed network packet arrives late!)
   ──► Cache now permanently holds stale data X, while DB holds Y!
   ```

### Why You Must Update DB FIRST, then Delete Cache:
If you delete cache *before* updating DB:
```
Thread A: Deletes Cache
Thread B: Reads Cache (Miss!) ──► Reads old DB value ──► Writes old DB value to Cache
Thread A: Updates DB with new value
──► Cache is now permanently STALE until TTL expires!
```

---

## 3. The 4 Classic Production Cache Disasters

```
┌───────────────────────────┬───────────────────────────────────────┬─────────────────────────────────────────┐
│ Disaster                  │ Root Cause                            │ Production Mitigation Strategy          │
├───────────────────────────┼───────────────────────────────────────┼─────────────────────────────────────────┤
│ 1. Cache Stampede         │ A hot key with millions of reads      │ 1. Mutex lock on cache miss (only 1     │
│ (Thundering Herd)         │ expires. All requests miss and hammer │    thread queries DB; others wait).     │
│                           │ the DB at the exact same millisecond. │ 2. Probabilistic early recomputation    │
│                           │                                       │    (XFetch algorithm).                  │
├───────────────────────────┼───────────────────────────────────────┼─────────────────────────────────────────┤
│ 2. Cache Avalanche        │ Massive numbers of keys expire at the │ 1. TTL Jitter: Add random offset        │
│                           │ same time, OR the Redis node crashes. │    (e.g., TTL = 3600s + rand(0, 300s)). │
│                           │ DB is crushed by cascading misses.    │ 2. High-Availability (Cluster/Sentinel).│
│                           │                                       │ 3. Circuit breaker (Resilience4j).      │
├───────────────────────────┼───────────────────────────────────────┼─────────────────────────────────────────┤
│ 3. Cache Penetration      │ Malicious/buggy requests query IDs    │ 1. Negative Caching: Cache null values  │
│                           │ that DO NOT exist in DB or Cache.     │    with a short TTL (e.g., 60s).        │
│                           │ Every request bypasses cache to DB.   │ 2. Bloom Filter in front of cache.      │
├───────────────────────────┼───────────────────────────────────────┼─────────────────────────────────────────┤
│ 4. Cache Breakdown        │ Extreme traffic on a single hot key   │ Local in-memory caching (Caffeine) in   │
│ (Hot Key)                 │ saturates the network bandwidth of    │ the Java app, or key replication across │
│                           │ the single Redis shard holding it.    │ shards (hotkey:1, hotkey:2, etc.).      │
└───────────────────────────┴───────────────────────────────────────┴─────────────────────────────────────────┘
```

---

## 4. The Replication Lag Race & Delayed Double Deletion

```
1. Thread A updates DB Primary.
2. Thread A evicts Redis cache.
3. Thread B reads cache (Miss!) -> queries DB Read Replica (which has 200ms lag).
4. Thread B reads stale old value from replica and writes it back to Redis.
5. Cache is now permanently stale!
```

### The Solution: Delayed Double Deletion
* Evict the cache key immediately upon database update.
* Dispatch an asynchronous delayed task (via AWS SQS delayed message or background executor with a 1-second delay).
* Execute a **second `UNLINK` on the cache key** to purge any stale reads loaded by lagging read replicas.

---

## 5. Production Java Implementation (Thundering Herd Protected)

```java
public ProductDTO getProduct(String id) {
    String cacheKey = "product:" + id;
    ProductDTO cached = getFromRedis(cacheKey);
    if (cached != null) return cached;

    // Cache Miss: Acquire mutex to prevent Stampede
    String lockKey = "lock:product:" + id;
    Boolean acquired = redisTemplate.opsForValue().setIfAbsent(lockKey, "1", Duration.ofSeconds(5));

    if (Boolean.TRUE.equals(acquired)) {
        try {
            // Strictly ONE thread queries the database
            ProductDTO dbProduct = productRepository.findById(id).orElse(null);
            if (dbProduct != null) {
                long jitter = ThreadLocalRandom.current().nextLong(30, 90);
                saveToRedis(cacheKey, dbProduct, Duration.ofSeconds(300 + jitter));
            } else {
                saveToRedis(cacheKey, NullPlaceholder.INSTANCE, Duration.ofSeconds(60));
            }
            return dbProduct;
        } finally {
            redisTemplate.delete(lockKey);
        }
    } else {
        // Other threads wait briefly and retry cache
        Thread.sleep(50);
        return getProduct(id);
    }
}
```
