package com.distributed.redis.lock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

/**
 * Module 5: Distributed Lock (Single-Instance / Cluster Pattern)
 * Features:
 * 1. Atomic acquisition via SET NX PX.
 * 2. Safe release via atomic Lua script checking ownership token before DEL.
 * 3. AutoCloseable LockHandle supporting modern try-with-resources.
 */
@Service
public class RedisDistributedLock {

    private static final Logger log = LoggerFactory.getLogger(RedisDistributedLock.class);

    private final StringRedisTemplate stringRedisTemplate;
    private final RedisScript<Long> safeReleaseLockScript;

    public RedisDistributedLock(
            StringRedisTemplate stringRedisTemplate,
            @Qualifier("safeReleaseLockScript") RedisScript<Long> safeReleaseLockScript) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.safeReleaseLockScript = safeReleaseLockScript;
    }

    /**
     * Attempts to acquire the lock. Returns an AutoCloseable LockHandle if acquired.
     *
     * @param lockKey   Resource lock key (e.g., lock:order:100)
     * @param timeoutMs Lock lease expiration time in milliseconds
     * @return Optional containing LockHandle if acquired, or empty if lock was held by someone else
     */
    public Optional<LockHandle> tryLock(String lockKey, long timeoutMs) {
        String token = UUID.randomUUID() + ":" + Thread.currentThread().getId();
        Boolean success = stringRedisTemplate.opsForValue()
                .setIfAbsent(lockKey, token, Duration.ofMillis(timeoutMs));

        if (Boolean.TRUE.equals(success)) {
            log.debug("Acquired lock for key: {} with token: {}", lockKey, token);
            return Optional.of(new LockHandle(lockKey, token, this));
        }

        log.debug("Failed to acquire lock for key: {}", lockKey);
        return Optional.empty();
    }

    /**
     * Safe release verifying token equality atomically in Redis via Lua.
     */
    public boolean release(String lockKey, String token) {
        Long result = stringRedisTemplate.execute(
                safeReleaseLockScript,
                Collections.singletonList(lockKey),
                token
        );

        boolean released = Long.valueOf(1).equals(result);
        if (released) {
            log.debug("Successfully released lock: {} with token: {}", lockKey, token);
        } else {
            log.warn("Failed to release lock: {} (Token mismatch or lock expired already!)", lockKey);
        }
        return released;
    }

    public static class LockHandle implements AutoCloseable {
        private final String lockKey;
        private final String token;
        private final RedisDistributedLock lockService;
        private boolean closed = false;

        public LockHandle(String lockKey, String token, RedisDistributedLock lockService) {
            this.lockKey = lockKey;
            this.token = token;
            this.lockService = lockService;
        }

        public String getLockKey() {
            return lockKey;
        }

        public String getToken() {
            return token;
        }

        @Override
        public void close() {
            if (!closed) {
                lockService.release(lockKey, token);
                closed = true;
            }
        }
    }
}
