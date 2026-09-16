package com.distributed.redis.stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.connection.stream.StringRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Module 8: Redis Streams Producer
 * Publishes structured events to Redis Streams with approximate stream trimming (MAXLEN ~).
 */
@Service
public class OrderStreamProducer {

    private static final Logger log = LoggerFactory.getLogger(OrderStreamProducer.class);
    public static final String ORDER_STREAM_KEY = "stream:orders";

    private final StringRedisTemplate stringRedisTemplate;

    public OrderStreamProducer(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    /**
     * Appends an event to the stream and trims to approximately 50,000 items to prevent RAM bloat.
     */
    public RecordId publishOrderCreated(String orderId, String userId, double amount) {
        Map<String, String> payload = Map.of(
                "orderId", orderId,
                "userId", userId,
                "amount", String.valueOf(amount),
                "timestamp", String.valueOf(System.currentTimeMillis())
        );

        StringRecord record = StreamRecords.string(payload).withStreamKey(ORDER_STREAM_KEY);
        RecordId recordId = stringRedisTemplate.opsForStream().add(record);

        // Approximate trim to keep memory footprint bounded
        stringRedisTemplate.opsForStream().trim(ORDER_STREAM_KEY, 50_000, true);

        log.info("Published order event to stream with recordId: {}", recordId);
        return recordId;
    }
}
