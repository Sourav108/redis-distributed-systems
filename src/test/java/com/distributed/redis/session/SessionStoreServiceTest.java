package com.distributed.redis.session;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SessionStoreServiceTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    private SessionStoreService sessionStoreService;

    @BeforeEach
    void setUp() {
        lenient().when(stringRedisTemplate.opsForHash()).thenReturn(hashOperations);
        sessionStoreService = new SessionStoreService(stringRedisTemplate);
    }

    @Test
    @DisplayName("Should create session in Redis Hash and set TTL")
    void testCreateSession() {
        Map<String, String> attrs = Map.of("userId", "123", "role", "ADMIN");
        sessionStoreService.createSession("sess_abc", attrs, Duration.ofMinutes(30));

        verify(hashOperations).putAll("session:sess_abc", attrs);
        verify(stringRedisTemplate).expire("session:sess_abc", Duration.ofMinutes(30));
    }

    @Test
    @DisplayName("Should retrieve attribute and refresh session expiration (Sliding TTL)")
    void testGetAttributeRefreshesTtl() {
        when(hashOperations.get("session:sess_abc", "role")).thenReturn("ADMIN");

        Optional<String> role = sessionStoreService.getAttribute("sess_abc", "role", Duration.ofMinutes(30));

        assertTrue(role.isPresent());
        assertEquals("ADMIN", role.get());
        verify(stringRedisTemplate).expire("session:sess_abc", Duration.ofMinutes(30));
    }

    @Test
    @DisplayName("Should invalidate session")
    void testInvalidateSession() {
        sessionStoreService.invalidateSession("sess_abc");
        verify(stringRedisTemplate).delete("session:sess_abc");
    }
}
