package com.distributed.redis.cache;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TtlCacheServiceTest {

    @Mock
    private RedisTemplate<String, Object> redisTemplate;

    @Mock
    private ValueOperations<String, Object> valueOperations;

    private TtlCacheService ttlCacheService;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        ttlCacheService = new TtlCacheService(redisTemplate);
    }

    @Test
    @DisplayName("Should shield database from penetration when null sentinel is cached")
    void testNegativeCachingShieldsDatabase() {
        when(valueOperations.get("user:non_existent")).thenReturn(TtlCacheService.NULL_SENTINEL);

        AtomicInteger dbHits = new AtomicInteger(0);
        String result = ttlCacheService.getOrLoad(
                "user:non_existent",
                Duration.ofMinutes(5),
                Duration.ofSeconds(30),
                Duration.ofSeconds(60),
                () -> {
                    dbHits.incrementAndGet();
                    return "ShouldNotHit";
                }
        );

        assertNull(result);
        assertEquals(0, dbHits.get());
    }

    @Test
    @DisplayName("Should cache null sentinel with short TTL when DB returns null")
    void testCachesNullSentinelOnMissingRecord() {
        when(valueOperations.get("user:404")).thenReturn(null);

        String result = ttlCacheService.getOrLoad(
                "user:404",
                Duration.ofMinutes(5),
                Duration.ofSeconds(30),
                Duration.ofSeconds(60),
                () -> null
        );

        assertNull(result);
        verify(valueOperations).set(eq("user:404"), eq(TtlCacheService.NULL_SENTINEL), eq(Duration.ofSeconds(60)));
    }
}
