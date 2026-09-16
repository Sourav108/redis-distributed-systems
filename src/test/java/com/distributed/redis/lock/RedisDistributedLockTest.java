package com.distributed.redis.lock;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.Collections;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RedisDistributedLockTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private RedisScript<Long> safeReleaseLockScript;

    private RedisDistributedLock lockService;

    @BeforeEach
    void setUp() {
        lenient().when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        lockService = new RedisDistributedLock(stringRedisTemplate, safeReleaseLockScript);
    }

    @Test
    @DisplayName("Should successfully acquire lock when key does not exist")
    void testSuccessfulLockAcquisition() {
        when(valueOperations.setIfAbsent(eq("lock:order:1"), anyString(), eq(Duration.ofMillis(5000))))
                .thenReturn(Boolean.TRUE);

        Optional<RedisDistributedLock.LockHandle> handle = lockService.tryLock("lock:order:1", 5000);

        assertTrue(handle.isPresent());
        assertEquals("lock:order:1", handle.get().getLockKey());
        assertNotNull(handle.get().getToken());
    }

    @Test
    @DisplayName("Should fail to acquire lock when already held by another client")
    void testFailedLockAcquisition() {
        when(valueOperations.setIfAbsent(eq("lock:order:1"), anyString(), eq(Duration.ofMillis(5000))))
                .thenReturn(Boolean.FALSE);

        Optional<RedisDistributedLock.LockHandle> handle = lockService.tryLock("lock:order:1", 5000);

        assertTrue(handle.isEmpty());
    }

    @Test
    @DisplayName("Safe release should execute Lua script with key and owner token")
    void testSafeReleaseViaLua() {
        String lockKey = "lock:order:1";
        String token = "uuid-123:1";

        when(stringRedisTemplate.execute(
                eq(safeReleaseLockScript),
                eq(Collections.singletonList(lockKey)),
                eq(token)
        )).thenReturn(1L);

        boolean released = lockService.release(lockKey, token);

        assertTrue(released);
        verify(stringRedisTemplate).execute(safeReleaseLockScript, Collections.singletonList(lockKey), token);
    }

    @Test
    @DisplayName("Safe release should return false if token mismatch occurs in Lua")
    void testFailedReleaseOnTokenMismatch() {
        String lockKey = "lock:order:1";
        String token = "uuid-wrong:1";

        when(stringRedisTemplate.execute(
                eq(safeReleaseLockScript),
                eq(Collections.singletonList(lockKey)),
                eq(token)
        )).thenReturn(0L);

        boolean released = lockService.release(lockKey, token);

        assertFalse(released);
    }

    @Test
    @DisplayName("AutoCloseable LockHandle should trigger release on close()")
    void testAutoCloseableRelease() {
        when(valueOperations.setIfAbsent(eq("lock:order:2"), anyString(), eq(Duration.ofMillis(5000))))
                .thenReturn(Boolean.TRUE);

        when(stringRedisTemplate.execute(
                eq(safeReleaseLockScript),
                eq(Collections.singletonList("lock:order:2")),
                anyString()
        )).thenReturn(1L);

        try (RedisDistributedLock.LockHandle handle = lockService.tryLock("lock:order:2", 5000).orElseThrow()) {
            assertNotNull(handle.getToken());
        }

        verify(stringRedisTemplate).execute(eq(safeReleaseLockScript), eq(Collections.singletonList("lock:order:2")), anyString());
    }
}
