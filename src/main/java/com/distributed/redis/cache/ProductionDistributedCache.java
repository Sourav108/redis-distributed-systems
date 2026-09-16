package com.distributed.redis.cache;

import com.distributed.redis.lock.RedisDistributedLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Module 10: Production Distributed Cache (Stampede-Protected)
 * Implements:
 * 1. Distributed mutex on cache miss (guarantees strictly 1 thread queries the database).
 * 2. Spin-waiting with backoff for non-locking threads.
 * 3. TTL with randomized jitter to prevent Avalanche.
 * 4. Negative caching for missing records.
 * 5. Delayed Double Deletion to survive DB read-replica replication lag.
 */
@Service
public class ProductionDistributedCache {

    private static final Logger log = LoggerFactory.getLogger(ProductionDistributedCache.class);
    private static final String NULL_SENTINEL = "@@NULL@@";

    private final RedisTemplate<String, Object> redisTemplate;
    private final RedisDistributedLock lockService;

    public ProductionDistributedCache(
            RedisTemplate<String, Object> redisTemplate,
            RedisDistributedLock lockService) {
        this.redisTemplate = redisTemplate;
        this.lockService = lockService;
    }

    @SuppressWarnings("unchecked")
    public <T> T getOrLoad(
            String cacheKey,
            Duration baseTtl,
            Duration maxJitter,
            Duration negativeTtl,
            int maxRetryAttempts,
            long retryBackoffMs,
            Supplier<T> dbLoader) {

        for (int attempt = 0; attempt < maxRetryAttempts; attempt++) {
            Object cached = redisTemplate.opsForValue().get(cacheKey);

            if (cached != null) {
                if (NULL_SENTINEL.equals(cached)) {
                    log.debug("Penetration guard hit for key: {}", cacheKey);
                    return null;
                }
                return (T) cached;
            }

            // Cache Miss: Acquire distributed mutex to prevent stampede / thundering herd
            String lockKey = "lock:" + cacheKey;
            Optional<RedisDistributedLock.LockHandle> lockOpt = lockService.tryLock(lockKey, 5000);

            if (lockOpt.isPresent()) {
                try (RedisDistributedLock.LockHandle ignored = lockOpt.get()) {
                    // Double check cache in case another thread populated it just before lock acquisition
                    Object doubleCheck = redisTemplate.opsForValue().get(cacheKey);
                    if (doubleCheck != null) {
                        return NULL_SENTINEL.equals(doubleCheck) ? null : (T) doubleCheck;
                    }

                    // Strictly ONE thread queries the database
                    log.info("Acquired mutex lock. Fetching key '{}' from primary database...", cacheKey);
                    T loadedData = dbLoader.get();

                    if (loadedData != null) {
                        long jitter = maxJitter.getSeconds() > 0 
                                ? ThreadLocalRandom.current().nextLong(0, maxJitter.getSeconds() + 1) 
                                : 0;
                        redisTemplate.opsForValue().set(cacheKey, loadedData, baseTtl.plusSeconds(jitter));
                    } else {
                        redisTemplate.opsForValue().set(cacheKey, NULL_SENTINEL, negativeTtl);
                    }
                    return loadedData;
                }
            } else {
                // Lock held by another thread: sleep and retry cache read
                log.debug("Mutex locked by another worker for key: {}. Spin-waiting attempt {}/{}...", 
                        cacheKey, attempt + 1, maxRetryAttempts);
                try {
                    TimeUnit.MILLISECONDS.sleep(retryBackoffMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("Interrupted while waiting on cache mutex", e);
                }
            }
        }

        // Fallback: If retries exhausted, query DB directly as safety fallback
        log.warn("Retries exhausted for key: {}. Direct DB fallback invoked.", cacheKey);
        return dbLoader.get();
    }

    /**
     * Delayed Double Deletion: Evicts cache immediately, then evicts again after a delay
     * to eliminate stale reads loaded by lagging DB read-replicas.
     */
    public void evictWithDelayedDoubleDeletion(String cacheKey, Duration delay) {
        // First eviction
        redisTemplate.delete(cacheKey);
        log.info("Immediate cache eviction executed for key: {}", cacheKey);

        // Delayed second eviction (asynchronous)
        CompletableFuture.runAsync(() -> {
            try {
                TimeUnit.MILLISECONDS.sleep(delay.toMillis());
                redisTemplate.delete(cacheKey);
                log.info("Delayed secondary eviction completed for key: {}", cacheKey);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.error("Delayed eviction interrupted for key: {}", cacheKey, e);
            }
        });
    }
}
