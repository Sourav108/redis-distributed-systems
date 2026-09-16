package com.distributed.redis.pubsub;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * Module 7: Pub/Sub Notification Publisher
 * Broadcasts ephemeral cache invalidation events to all connected microservice instances.
 */
@Service
public class CacheInvalidationPublisher {

    private static final Logger log = LoggerFactory.getLogger(CacheInvalidationPublisher.class);
    public static final String CACHE_INVALIDATION_TOPIC = "events:cache:invalidation";

    private final StringRedisTemplate stringRedisTemplate;

    public CacheInvalidationPublisher(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public void publishInvalidation(String cacheKey) {
        log.info("Broadcasting cache invalidation event for key: {}", cacheKey);
        stringRedisTemplate.convertAndSend(CACHE_INVALIDATION_TOPIC, cacheKey);
    }
}
