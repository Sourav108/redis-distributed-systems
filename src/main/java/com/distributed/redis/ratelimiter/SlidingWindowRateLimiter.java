package com.distributed.redis.ratelimiter;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;

/**
 * Module 4: Lua-Based Sliding-Window Rate Limiter
 * Executes atomic rolling window rate limiting using a Redis Sorted Set (ZSET).
 * Eliminates race conditions and avoids border-burst flaws inherent in fixed windows.
 */
@Service
public class SlidingWindowRateLimiter {

    private final StringRedisTemplate stringRedisTemplate;
    private final RedisScript<Long> rateLimiterScript;

    public SlidingWindowRateLimiter(
            StringRedisTemplate stringRedisTemplate,
            @Qualifier("rateLimiterScript") RedisScript<Long> rateLimiterScript) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.rateLimiterScript = rateLimiterScript;
    }

    /**
     * Evaluates if a request is allowed under the sliding window limit.
     *
     * @param clientIdentifier User ID, API Key, or Client IP
     * @param limit            Maximum allowed requests within window
     * @param windowDuration   Rolling window duration
     * @return true if allowed, false if rate limited (HTTP 429)
     */
    public boolean tryAcquire(String clientIdentifier, int limit, Duration windowDuration) {
        String key = "ratelimit:" + clientIdentifier;
        long nowMillis = Instant.now().toEpochMilli();
        long windowMillis = windowDuration.toMillis();

        Long result = stringRedisTemplate.execute(
                rateLimiterScript,
                Collections.singletonList(key),
                String.valueOf(nowMillis),
                String.valueOf(windowMillis),
                String.valueOf(limit)
        );

        return Long.valueOf(1).equals(result);
    }
}
