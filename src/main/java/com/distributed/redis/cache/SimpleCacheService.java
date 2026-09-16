package com.distributed.redis.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Module 1: Simple Cache (Cache-Aside Pattern)
 * Provides baseline get-or-load semantics with hit/miss telemetry.
 */
@Service
public class SimpleCacheService {

    private static final Logger log = LoggerFactory.getLogger(SimpleCacheService.class);

    private final RedisTemplate<String, Object> redisTemplate;
    private final AtomicLong cacheHits = new AtomicLong(0);
    private final AtomicLong cacheMisses = new AtomicLong(0);

    public SimpleCacheService(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @SuppressWarnings("unchecked")
    public <T> T getOrLoad(String key, Supplier<T> dbFallback) {
        Object cached = redisTemplate.opsForValue().get(key);
        if (cached != null) {
            cacheHits.incrementAndGet();
            log.debug("Cache HIT for key: {}", key);
            return (T) cached;
        }

        cacheMisses.incrementAndGet();
        log.debug("Cache MISS for key: {}. Loading from database...", key);
        T loaded = dbFallback.get();
        if (loaded != null) {
            redisTemplate.opsForValue().set(key, loaded);
        }
        return loaded;
    }

    public void put(String key, Object value) {
        redisTemplate.opsForValue().set(key, value);
    }

    public void evict(String key) {
        redisTemplate.delete(key);
    }

    public long getCacheHits() {
        return cacheHits.get();
    }

    public long getCacheMisses() {
        return cacheMisses.get();
    }

    public double getHitRatio() {
        long hits = cacheHits.get();
        long total = hits + cacheMisses.get();
        return total == 0 ? 0.0 : (double) hits / total;
    }
}
