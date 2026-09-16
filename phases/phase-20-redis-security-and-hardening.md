# Phase 20: Redis Security & Hardening

---

## 1. The Threat Model: Why Redis is Targeted

Historically, Redis was designed for trusted internal networks with zero security controls.
* **Public Internet Exposure (The #1 Breach Vector):** Thousands of Redis instances exposed to `0.0.0.0:6379` without authentication are routinely compromised by cryptomining botnets via `CONFIG SET dir /root/.ssh` and writing unauthorized `authorized_keys`.
* **Remote Code Execution (RCE):** Attackers exploit commands like `CONFIG`, `MODULE LOAD`, and `EVAL` to execute arbitrary shell commands.

---

## 2. Production Hardening Checklist

### A. Disable / Rename Dangerous Commands
In `redis.conf`:
```text
rename-command FLUSHALL ""
rename-command FLUSHDB  ""
rename-command CONFIG   "ADMIN_CONFIG_SECRET_981273"
rename-command KEYS     ""
rename-command DEBUG    ""
rename-command SHUTDOWN "ADMIN_SHUTDOWN_SECRET"
```

### B. Network Isolation & Protected Mode
* **Private Binding:** Never bind to `0.0.0.0`. Bind strictly to private VPC interfaces:
  ```text
  bind 10.0.4.12 127.0.0.1
  ```
* **Protected Mode:** Ensure `protected-mode yes` is enabled. Redis will reject external requests if no password is configured.

### C. Run as Non-Root User
Never run Redis as the Linux `root` user. Use dedicated system users:
```bash
sudo useradd -r -s /bin/false redis
chown -R redis:redis /var/lib/redis
```

---

## 3. Redis 6+ Access Control Lists (ACLs)

Redis 6 replaced the single global `requirepass` with granular, per-user ACLs.

### Least-Privilege ACL Design per Microservice:

```text
# 1. Order Service (Read/Write access only to order:* keys)
ACL SETUSER order_service on >StrongOrderPass ~order:* +@read +@write -@admin

# 2. Analytics Service (Read-only access to metrics:* keys)
ACL SETUSER analytics_service on >StrongAnalyticsPass ~metrics:* +@read -@write -@admin

# 3. Cache Invalidation Worker (Only Pub/Sub on events:cache)
ACL SETUSER cache_worker on >StrongCachePass resetchannels &events:cache +subscribe +publish
```

---

## 4. Encryption: TLS in Transit & At Rest

* **In-Transit Encryption:** Encrypt client-to-server and inter-node cluster gossip communication:
  ```text
  tls-port 6379
  port 0
  tls-cert-file /etc/ssl/redis.crt
  tls-key-file /etc/ssl/redis.key
  tls-ca-cert-file /etc/ssl/ca.crt
  tls-auth-clients yes
  ```
* **At-Rest Encryption:** Handled at the infrastructure layer (e.g., AWS KMS customer-managed keys for EBS volumes or AWS ElastiCache encryption at rest).
