package com.distributed.redis.cache;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SimpleCacheServiceTest {

    @Mock
    private RedisTemplate<String, Object> redisTemplate;

    @Mock
    private ValueOperations<String, Object> valueOperations;

    private SimpleCacheService simpleCacheService;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        simpleCacheService = new SimpleCacheService(redisTemplate);
    }

    @Test
    @DisplayName("Should return cached value and record cache hit")
    void testCacheHit() {
        when(valueOperations.get("user:1")).thenReturn("CachedValue");

        AtomicInteger dbQueries = new AtomicInteger(0);
        String result = simpleCacheService.getOrLoad("user:1", () -> {
            dbQueries.incrementAndGet();
            return "FromDb";
        });

        assertEquals("CachedValue", result);
        assertEquals(0, dbQueries.get());
        assertEquals(1, simpleCacheService.getCacheHits());
        assertEquals(0, simpleCacheService.getCacheMisses());
        assertEquals(1.0, simpleCacheService.getHitRatio());
    }

    @Test
    @DisplayName("Should query DB fallback and populate cache on cache miss")
    void testCacheMiss() {
        when(valueOperations.get("user:2")).thenReturn(null);

        AtomicInteger dbQueries = new AtomicInteger(0);
        String result = simpleCacheService.getOrLoad("user:2", () -> {
            dbQueries.incrementAndGet();
            return "FromDb";
        });

        assertEquals("FromDb", result);
        assertEquals(1, dbQueries.get());
        assertEquals(0, simpleCacheService.getCacheHits());
        assertEquals(1, simpleCacheService.getCacheMisses());
        assertEquals(0.0, simpleCacheService.getHitRatio());
        verify(valueOperations).set("user:2", "FromDb");
    }

    @Test
    @DisplayName("Should evict key from Redis")
    void testEvict() {
        simpleCacheService.evict("user:3");
        verify(redisTemplate).delete("user:3");
    }
}
