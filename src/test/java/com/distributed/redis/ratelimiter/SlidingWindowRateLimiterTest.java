package com.distributed.redis.ratelimiter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlidingWindowRateLimiterTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private RedisScript<Long> rateLimiterScript;

    private SlidingWindowRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        rateLimiter = new SlidingWindowRateLimiter(stringRedisTemplate, rateLimiterScript);
    }

    @Test
    @DisplayName("Should permit request when within rate limit")
    void testRequestAllowed() {
        when(stringRedisTemplate.execute(
                eq(rateLimiterScript),
                eq(Collections.singletonList("ratelimit:client_1")),
                anyString(),
                eq("60000"),
                eq("10")
        )).thenReturn(1L);

        boolean allowed = rateLimiter.tryAcquire("client_1", 10, Duration.ofMinutes(1));

        assertTrue(allowed);
    }

    @Test
    @DisplayName("Should reject request when rate limit exceeded")
    void testRequestBlocked() {
        when(stringRedisTemplate.execute(
                eq(rateLimiterScript),
                eq(Collections.singletonList("ratelimit:client_1")),
                anyString(),
                eq("60000"),
                eq("10")
        )).thenReturn(0L);

        boolean allowed = rateLimiter.tryAcquire("client_1", 10, Duration.ofMinutes(1));

        assertFalse(allowed);
    }
}
