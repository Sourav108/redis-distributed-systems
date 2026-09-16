package com.distributed.redis.session;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/**
 * Module 6: Ephemeral Session Store
 * Manages distributed user sessions using Redis Hashes with sliding TTL renewal.
 */
@Service
public class SessionStoreService {

    private static final String SESSION_PREFIX = "session:";
    private final StringRedisTemplate stringRedisTemplate;

    public SessionStoreService(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public void createSession(String sessionId, Map<String, String> attributes, Duration ttl) {
        String key = SESSION_PREFIX + sessionId;
        stringRedisTemplate.opsForHash().putAll(key, attributes);
        stringRedisTemplate.expire(key, ttl);
    }

    public Optional<String> getAttribute(String sessionId, String attributeKey, Duration refreshTtl) {
        String key = SESSION_PREFIX + sessionId;
        Object value = stringRedisTemplate.opsForHash().get(key, attributeKey);

        if (value != null) {
            // Sliding window: refresh session lifetime on active access
            stringRedisTemplate.expire(key, refreshTtl);
            return Optional.of((String) value);
        }

        return Optional.empty();
    }

    public Map<Object, Object> getAllAttributes(String sessionId, Duration refreshTtl) {
        String key = SESSION_PREFIX + sessionId;
        Map<Object, Object> entries = stringRedisTemplate.opsForHash().entries(key);
        if (!entries.isEmpty()) {
            stringRedisTemplate.expire(key, refreshTtl);
        }
        return entries;
    }

    public void setAttribute(String sessionId, String attributeKey, String attributeValue) {
        String key = SESSION_PREFIX + sessionId;
        stringRedisTemplate.opsForHash().put(key, attributeKey, attributeValue);
    }

    public void invalidateSession(String sessionId) {
        stringRedisTemplate.delete(SESSION_PREFIX + sessionId);
    }
}
