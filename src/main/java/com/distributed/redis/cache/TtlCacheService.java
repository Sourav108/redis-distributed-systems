package com.distributed.redis.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * Module 2: TTL Cache
 * Implements:
 * 1. Cache Avalanche Defense: Randomized TTL Jitter (baseTTL + rand(0, jitterSeconds))
 * 2. Cache Penetration Defense: Negative caching for missing DB records with short TTL
 */
@Service
public class TtlCacheService {

    private static final Logger log = LoggerFactory.getLogger(TtlCacheService.class);
    public static final String NULL_SENTINEL = "@@NULL_PLACEHOLDER@@";

    private final RedisTemplate<String, Object> redisTemplate;

    public TtlCacheService(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @SuppressWarnings("unchecked")
    public <T> T getOrLoad(String key, Duration baseTtl, Duration maxJitter, Duration negativeTtl, Supplier<T> dbLoader) {
        Object cached = redisTemplate.opsForValue().get(key);

        if (cached != null) {
            if (NULL_SENTINEL.equals(cached)) {
                log.debug("Cache HIT on NULL sentinel for key: {}. Shielding DB from penetration.", key);
                return null;
            }
            log.debug("Cache HIT for key: {}", key);
            return (T) cached;
        }

        log.debug("Cache MISS for key: {}. Fetching from source...", key);
        T value = dbLoader.get();

        if (value != null) {
            // Apply randomized TTL jitter
            long jitterSeconds = maxJitter.getSeconds() > 0 
                    ? ThreadLocalRandom.current().nextLong(0, maxJitter.getSeconds() + 1) 
                    : 0;
            Duration effectiveTtl = baseTtl.plusSeconds(jitterSeconds);
            redisTemplate.opsForValue().set(key, value, effectiveTtl);
            log.debug("Cached key: {} with jittered TTL: {}s", key, effectiveTtl.getSeconds());
        } else {
            // Negative caching to defend against penetration
            redisTemplate.opsForValue().set(key, NULL_SENTINEL, negativeTtl);
            log.debug("Cached NULL sentinel for key: {} with short TTL: {}s", key, negativeTtl.getSeconds());
        }

        return value;
    }

    public Long getRemainingTtlSeconds(String key) {
        return redisTemplate.getExpire(key);
    }

    public void evict(String key) {
        redisTemplate.delete(key);
    }
}
