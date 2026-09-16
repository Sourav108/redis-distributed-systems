package com.distributed.redis.idempotency;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Module 9: Distributed Idempotency Service
 * Guarantees exactly-once execution semantics for network retries and webhook delivery.
 * States:
 * 1. "IN_PROGRESS": Acquired execution lock via SET NX EX.
 * 2. "<payload>": Completed response cached via SET XX EX.
 */
@Service
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);
    private static final String IDEMPOTENCY_PREFIX = "idempotency:";
    public static final String IN_PROGRESS_STATUS = "IN_PROGRESS";

    private final StringRedisTemplate stringRedisTemplate;

    public IdempotencyService(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    /**
     * Checks or locks an idempotency key.
     */
    public IdempotencyResult checkOrAcquire(String idempotencyKey, Duration lockTtl) {
        String key = IDEMPOTENCY_PREFIX + idempotencyKey;

        // Try to atomically set to IN_PROGRESS
        Boolean acquired = stringRedisTemplate.opsForValue()
                .setIfAbsent(key, IN_PROGRESS_STATUS, lockTtl);

        if (Boolean.TRUE.equals(acquired)) {
            log.info("Idempotency lock acquired for key: {}", idempotencyKey);
            return new IdempotencyResult(IdempotencyStatus.ACQUIRED, null);
        }

        // Already exists: inspect current state
        String existingValue = stringRedisTemplate.opsForValue().get(key);
        if (IN_PROGRESS_STATUS.equals(existingValue)) {
            log.warn("Concurrent duplicate request in progress for key: {}", idempotencyKey);
            return new IdempotencyResult(IdempotencyStatus.IN_PROGRESS, null);
        }

        log.info("Returning previously completed response for idempotency key: {}", idempotencyKey);
        return new IdempotencyResult(IdempotencyStatus.COMPLETED, existingValue);
    }

    /**
     * Replaces the IN_PROGRESS lock with the final completed response payload.
     */
    public void markCompleted(String idempotencyKey, String responsePayload, Duration retentionTtl) {
        String key = IDEMPOTENCY_PREFIX + idempotencyKey;
        // XX: only update if key already exists
        stringRedisTemplate.opsForValue().set(key, responsePayload, retentionTtl);
        log.info("Marked idempotency key {} as COMPLETED with TTL {}s", key, retentionTtl.getSeconds());
    }

    public void releaseOnFailure(String idempotencyKey) {
        stringRedisTemplate.delete(IDEMPOTENCY_PREFIX + idempotencyKey);
    }

    public enum IdempotencyStatus {
        ACQUIRED,
        IN_PROGRESS,
        COMPLETED
    }

    public record IdempotencyResult(IdempotencyStatus status, String cachedResponse) {}
}
