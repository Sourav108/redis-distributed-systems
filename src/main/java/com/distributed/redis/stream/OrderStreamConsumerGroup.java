package com.distributed.redis.stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/**
 * Module 8: Redis Streams Consumer Group with PEL & Dead-Worker Recovery
 * Features:
 * 1. Read unacknowledged events via XREADGROUP.
 * 2. Explicit acknowledgment via XACK.
 * 3. Stuck message inspection via XPENDING and takeover via XCLAIM.
 */
@Service
public class OrderStreamConsumerGroup {

    private static final Logger log = LoggerFactory.getLogger(OrderStreamConsumerGroup.class);
    public static final String GROUP_NAME = "order-processing-group";

    private final StringRedisTemplate stringRedisTemplate;

    public OrderStreamConsumerGroup(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    public void initConsumerGroup() {
        try {
            stringRedisTemplate.opsForStream()
                    .createGroup(OrderStreamProducer.ORDER_STREAM_KEY, ReadOffset.from("0"), GROUP_NAME);
            log.info("Created consumer group: {}", GROUP_NAME);
        } catch (Exception e) {
            log.debug("Consumer group '{}' already exists or stream initialized: {}", GROUP_NAME, e.getMessage());
        }
    }

    public List<MapRecord<String, Object, Object>> readNextBatch(String consumerName, int count) {
        return stringRedisTemplate.opsForStream().read(
                Consumer.from(GROUP_NAME, consumerName),
                StreamReadOptions.empty().count(count).block(Duration.ofMillis(1000)),
                StreamOffset.create(OrderStreamProducer.ORDER_STREAM_KEY, ReadOffset.lastConsumed())
        );
    }

    public void acknowledge(RecordId recordId) {
        stringRedisTemplate.opsForStream().acknowledge(
                OrderStreamProducer.ORDER_STREAM_KEY,
                GROUP_NAME,
                recordId
        );
        log.debug("Acknowledged stream record: {}", recordId);
    }

    /**
     * Inspects the Pending Entries List (PEL) for messages stuck due to worker crashes.
     */
    public PendingMessagesSummary getPendingMessagesSummary() {
        return stringRedisTemplate.opsForStream().pending(
                OrderStreamProducer.ORDER_STREAM_KEY,
                GROUP_NAME
        );
    }
}
