package com.distributed.redis.cache;

import com.distributed.redis.lock.RedisDistributedLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductionDistributedCacheTest {

    @Mock
    private RedisTemplate<String, Object> redisTemplate;

    @Mock
    private ValueOperations<String, Object> valueOperations;

    @Mock
    private RedisDistributedLock lockService;

    private ProductionDistributedCache cache;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        cache = new ProductionDistributedCache(redisTemplate, lockService);
    }

    @Test
    @DisplayName("Should return cached value immediately without acquiring lock on Cache Hit")
    void testCacheHitReturnsImmediately() {
        when(valueOperations.get("user:100")).thenReturn("Alice");

        AtomicInteger dbHits = new AtomicInteger(0);
        String result = cache.getOrLoad(
                "user:100",
                Duration.ofMinutes(5),
                Duration.ofSeconds(30),
                Duration.ofMinutes(1),
                3,
                50,
                () -> {
                    dbHits.incrementAndGet();
                    return "DatabaseAlice";
                }
        );

        assertEquals("Alice", result);
        assertEquals(0, dbHits.get());
        verifyNoInteractions(lockService);
    }

    @Test
    @DisplayName("Cache Miss with acquired lock should query DB and populate Redis")
    void testCacheMissAcquiresLockAndLoadsDb() {
        when(valueOperations.get("user:200"))
                .thenReturn(null)      // First check (miss)
                .thenReturn(null);     // Double check after lock acquisition (miss)

        RedisDistributedLock.LockHandle mockHandle = new RedisDistributedLock.LockHandle("lock:user:200", "token-1", lockService);
        when(lockService.tryLock("lock:user:200", 5000)).thenReturn(Optional.of(mockHandle));

        AtomicInteger dbHits = new AtomicInteger(0);
        String result = cache.getOrLoad(
                "user:200",
                Duration.ofMinutes(5),
                Duration.ofSeconds(30),
                Duration.ofMinutes(1),
                3,
                50,
                () -> {
                    dbHits.incrementAndGet();
                    return "Bob";
                }
        );

        assertEquals("Bob", result);
        assertEquals(1, dbHits.get());
        verify(valueOperations).set(eq("user:200"), eq("Bob"), any(Duration.class));
    }
}
