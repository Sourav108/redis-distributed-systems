package com.distributed.redis.idempotency;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private IdempotencyService idempotencyService;

    @BeforeEach
    void setUp() {
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
        idempotencyService = new IdempotencyService(stringRedisTemplate);
    }

    @Test
    @DisplayName("Should successfully acquire idempotency lock when request is first received")
    void testFirstTimeRequestAcquired() {
        String key = "req-uuid-1";
        when(valueOperations.setIfAbsent(eq("idempotency:" + key), eq("IN_PROGRESS"), eq(Duration.ofSeconds(60))))
                .thenReturn(Boolean.TRUE);

        IdempotencyService.IdempotencyResult result = idempotencyService.checkOrAcquire(key, Duration.ofSeconds(60));

        assertEquals(IdempotencyService.IdempotencyStatus.ACQUIRED, result.status());
        assertNull(result.cachedResponse());
    }

    @Test
    @DisplayName("Should return IN_PROGRESS when concurrent identical request arrives")
    void testConcurrentInProgressRequest() {
        String key = "req-uuid-2";
        when(valueOperations.setIfAbsent(eq("idempotency:" + key), eq("IN_PROGRESS"), eq(Duration.ofSeconds(60))))
                .thenReturn(Boolean.FALSE);
        when(valueOperations.get("idempotency:" + key)).thenReturn("IN_PROGRESS");

        IdempotencyService.IdempotencyResult result = idempotencyService.checkOrAcquire(key, Duration.ofSeconds(60));

        assertEquals(IdempotencyService.IdempotencyStatus.IN_PROGRESS, result.status());
        assertNull(result.cachedResponse());
    }

    @Test
    @DisplayName("Should return COMPLETED with cached JSON response on subsequent retries")
    void testCompletedRequestReturnsCachedResponse() {
        String key = "req-uuid-3";
        String cachedJson = "{\"status\":\"SUCCESS\",\"chargeId\":\"ch_999\"}";

        when(valueOperations.setIfAbsent(eq("idempotency:" + key), eq("IN_PROGRESS"), eq(Duration.ofSeconds(60))))
                .thenReturn(Boolean.FALSE);
        when(valueOperations.get("idempotency:" + key)).thenReturn(cachedJson);

        IdempotencyService.IdempotencyResult result = idempotencyService.checkOrAcquire(key, Duration.ofSeconds(60));

        assertEquals(IdempotencyService.IdempotencyStatus.COMPLETED, result.status());
        assertEquals(cachedJson, result.cachedResponse());
    }

    @Test
    @DisplayName("Marking completed should cache the response payload")
    void testMarkCompleted() {
        String key = "req-uuid-4";
        String payload = "{\"result\":\"ok\"}";
        Duration ttl = Duration.ofHours(24);

        idempotencyService.markCompleted(key, payload, ttl);

        verify(valueOperations).set("idempotency:" + key, payload, ttl);
    }
}
