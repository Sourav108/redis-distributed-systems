# Phase 10: Redis + Spring Boot & Connection Drivers

---

## 1. Lettuce vs. Jedis: The SDE-2 Comparison

Spring Boot switched its default Redis driver from **Jedis** to **Lettuce** in Spring Boot 2.0. Interviewers frequently ask why.

```
JEDIS (Thread-Unsafe / 1 Conn per Thread)        LETTUCE (Netty / Multiplexed Channel)

 Thread 1 ──► [Conn 1] ──┐                        Thread 1 ──┐
 Thread 2 ──► [Conn 2] ──┼──► Redis Server        Thread 2 ──┼──► [Shared Netty Channel] ──► Redis
 Thread 3 ──► [Conn 3] ──┘                        Thread 3 ──┘   (Multiplexed & Non-blocking)
(Requires JedisPool with 500 connections)        (1 Connection handles hundreds of threads)
```

| Dimension | **Jedis** | **Lettuce** (Spring Default) |
| :--- | :--- | :--- |
| **Architecture** | Synchronous, blocking I/O (raw sockets) | Asynchronous, non-blocking I/O via **Netty** |
| **Thread Safety** | **Not thread-safe.** An instance cannot be shared across threads. | **Thread-safe.** A single connection can be shared across multiple threads. |
| **Connection Overhead** | Requires large connection pools (`JedisPool`). 100 concurrent threads require 100 open TCP connections. | A single TCP connection handles hundreds of threads via Netty channel multiplexing. |
| **Reactive Support** | None (pure imperative). | Full reactive support via **Project Reactor** (`ReactiveRedisTemplate`). |
| **When to Pool Lettuce** | Pooling is mandatory. | Pooling is generally **optional/unnecessary**, **EXCEPT** when using blocking commands (`BLPOP`, `BRPOP`) or transactions (`MULTI`/`EXEC`), which tie up a dedicated connection. |

---

## 2. The Serialization Trap: `\xac\xed\x00\x05`

By default, Spring Boot’s `RedisTemplate<Object, Object>` uses `JdkSerializationRedisSerializer`.

```text
redis-cli> KEYS *
1) "\xac\xed\x00\x05t\x00\x08user:100"
```

### Why `JdkSerializationRedisSerializer` is Banned in Production:
1. **Unreadable in CLI:** Adds binary Java type headers to both keys and values.
2. **Cross-Language Incompatibility:** Python, Go, or Node.js microservices cannot read this binary format.
3. **Fragile Deployment:** Modifying the Java class (`serialVersionUID` mismatch) causes deserialization crashes on existing cached data.
4. **Security Risk:** Java deserialization vulnerabilities (RCE exploits).

---

## 3. Production-Ready Spring Boot Configuration

```java
@Configuration
@EnableCaching
public class RedisConfig {

    @Bean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory connectionFactory) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);

        // String Serializer for Keys
        StringRedisSerializer stringSerializer = new StringRedisSerializer();
        template.setKeySerializer(stringSerializer);
        template.setHashKeySerializer(stringSerializer);

        // Jackson JSON Serializer for Values
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        objectMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        GenericJackson2JsonRedisSerializer jsonSerializer = 
            new GenericJackson2JsonRedisSerializer(objectMapper);

        template.setValueSerializer(jsonSerializer);
        template.setHashValueSerializer(jsonSerializer);

        template.afterPropertiesSet();
        return template;
    }

    @Bean
    public StringRedisTemplate stringRedisTemplate(RedisConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }
}
```

---

## 4. SDE-2 Interview Questions

### Q1: Why might adding a large connection pool (e.g., max-active = 500) to Lettuce degrade performance?
> **Model Answer:**  
> "Lettuce is built on Netty's asynchronous event loops. A single TCP connection can pipeline and multiplex thousands of concurrent requests across threads without blocking. Forcing a pool of 500 connections creates 500 separate Netty channels, burning CPU cycles on thread scheduling, connection acquisition/release locks in `commons-pool2`, and increasing socket descriptors on both the app and Redis. In 95% of workloads, 1 to 5 shared Lettuce connections outperform a pool of 500."

### Q2: In what specific Redis use cases in Spring Boot MUST you allocate dedicated connections?
> **Model Answer:**  
> 1. **Blocking Commands (`BLPOP`, `BRPOP`, `BZPOPMIN`):** These hold the TCP connection open indefinitely waiting for data. If executed on the shared connection, they block all other threads from using that channel.
> 2. **Transactions (`MULTI`/`EXEC`):** Once a connection enters `MULTI` mode, all subsequent commands on that specific connection are queued. Sharing it would contaminate unrelated threads' operations.
> 3. **Pub/Sub Subscriptions:** A connection in subscription mode (`SUBSCRIBE`) enters a dedicated state and can only issue subscribe/unsubscribe commands.
