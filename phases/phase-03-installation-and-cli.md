# Phase 3: Installation, Configuration & CLI

---

## 1. Running Redis Locally & Via Docker

### A. Local Machine (macOS via Homebrew)
```bash
# Install Redis
brew install redis

# Start Redis in background
brew services start redis

# Verify with redis-cli
redis-cli ping
# Response: PONG
```

### B. Production Docker Compose (Recommended)
This is the configuration used in our reference project:
```yaml
version: '3.8'

services:
  redis:
    image: redis:7.2-alpine
    container_name: redis-mastery-standalone
    command: >
      redis-server 
      --appendonly yes 
      --appendfsync everysec 
      --maxmemory 512mb 
      --maxmemory-policy volatile-lru 
      --activedefrag yes
    ports:
      - "6379:6379"
    volumes:
      - redis-data:/data
    restart: unless-stopped
    healthcheck:
      test: ["CMD", "redis-cli", "ping"]
      interval: 5s
      timeout: 3s
      retries: 5

volumes:
  redis-data:
    driver: local
```

---

## 2. Essential `redis.conf` Parameters for SDE-2s

```text
# Network & Binding
bind 127.0.0.1 -::1          # Restrict to local/VPC interfaces only
protected-mode yes           # Reject external connections without auth
port 6379                    # Default port
tcp-backlog 511              # TCP listen backlog queue

# Memory Limits & Eviction
maxmemory 4gb                # Cap total physical RAM usage
maxmemory-policy volatile-lru# Eviction rule when maxmemory is breached
maxmemory-samples 5          # Number of keys sampled for approximated LRU

# Durability (AOF & RDB)
appendonly yes               # Enable Append-Only File
appendfsync everysec         # Flush AOF to disk at 1Hz
aof-use-rdb-preamble yes     # Enable modern Hybrid persistence (RDB + AOF)
save 900 1                   # RDB snapshot fallback

# Memory Defragmentation
activedefrag yes             # Reclaim memory fragmentation without restarts
```

---

## 3. Connecting Spring Boot to Redis

In `application.yml`:
```yaml
spring:
  data:
    redis:
      host: ${REDIS_HOST:localhost}
      port: ${REDIS_PORT:6379}
      timeout: 2000ms
      lettuce:
        pool:
          enabled: false     # Lettuce multiplexes over shared connection
        shutdown-timeout: 100ms
```

---

## 4. Operational CLI Syntax

```bash
# Connect to specific host, port, and database
redis-cli -h 127.0.0.1 -p 6379 -a "mypassword" -n 0

# Connect over TLS (AWS ElastiCache In-Transit Encryption)
redis-cli -h my-cluster.cache.amazonaws.com -p 6379 --tls

# Execute command non-interactively
redis-cli ping
redis-cli INFO memory | grep used_memory_human

# Scan for big keys non-intrusively
redis-cli --bigkeys

# Scan for hot keys (requires LFU policy)
redis-cli --hotkeys
```
