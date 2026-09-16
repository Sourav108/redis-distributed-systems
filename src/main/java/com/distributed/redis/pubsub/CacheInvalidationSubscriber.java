package com.distributed.redis.pubsub;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Module 7: Pub/Sub Notification Subscriber
 * Receives cache invalidation broadcasts and purges local application heap memory.
 */
@Component
public class CacheInvalidationSubscriber implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(CacheInvalidationSubscriber.class);

    // Mock local in-memory L1 cache (e.g. Caffeine representation)
    private final Set<String> localMemoryCache = ConcurrentHashMap.newKeySet();

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String cacheKey = new String(message.getBody(), StandardCharsets.UTF_8);
        log.info("Received Pub/Sub invalidation signal for key: {}. Evicting from local memory.", cacheKey);
        localMemoryCache.remove(cacheKey);
    }

    public void putLocal(String key) {
        localMemoryCache.add(key);
    }

    public boolean containsLocal(String key) {
        return localMemoryCache.contains(key);
    }

    public int localCacheSize() {
        return localMemoryCache.size();
    }
}
