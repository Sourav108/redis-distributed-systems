# Phase 8: Atomicity, Transactions & Concurrency

---

## 1. Command Atomicity vs. Transaction Atomicity

* **Individual Command Atomicity:** Every single Redis command (`INCR`, `HSET`, `LPUSH`) is natively atomic. Because execution is single-threaded, no other command can interleave in the middle of an `INCR`.
* **Multi-Command Atomicity (`MULTI` / `EXEC`):** Guarantees that a sequence of commands will execute **sequentially as an isolated block without commands from any other client interleaving**.

```
Client 1: MULTI ──► SET a 1 ──► SET b 2 ───────────────► EXEC
                                                           │
                                                           ▼ (Executes uninterrupted)
Redis:                                               [ SET a 1 ]
                                                     [ SET b 2 ]
                                                           ▲
Client 2:                INCR a (Sits in TCP buffer) ──────┘ (Must wait until EXEC finishes)
```

---

## 2. Why Redis Has No Rollback (The Interview Trap)

> **The Big Interview Misconception:** *"Redis transactions provide rollback on failure just like SQL transactions."*  
> **The Truth:** **False.** Redis transactions provide isolation and serialization, but they **do not provide rollback**.

Consider this transaction:
```text
MULTI
SET user:name "Alice"
INCR user:name             <-- Fails at runtime! Cannot increment a string!
SET user:email "a@b.com"
EXEC
```

**Execution Output:**
```text
1) OK
2) (error) WRONGTYPE Operation against a key holding the wrong kind of value
3) OK
```
* `user:name` is set to `"Alice"`.
* `INCR` fails with an error.
* `user:email` is **still successfully set** to `"a@b.com"`!
* **There is NO rollback.**

#### Why antirez Designed It Without Rollback:
1. **Redis errors are developer bugs:** A runtime error in Redis (like calling `INCR` on a non-integer) is caused by bad code logic, not hardware failure or row-level constraint conflicts (like foreign keys).
2. **Performance:** Supporting rollback requires maintaining a complex undo log / WAL in memory, which would degrade Redis’s core performance advantage.

---

## 3. Optimistic Locking: The `WATCH` Command

In a distributed application, naive Read-Modify-Write is susceptible to race conditions:

```
Thread A: GET account:100 (reads $100)
Thread B: GET account:100 (reads $100)
Thread A: SET account:100 $90  (Debits $10)
Thread B: SET account:100 $80  (Debits $20) ──► Thread A's debit is LOST!
```

#### The Fix: Optimistic Concurrency Control (OCC) with `WATCH`
```text
WATCH account:100
val = GET account:100
new_val = val - 10
MULTI
SET account:100 new_val
EXEC
```

```
Client A                          Redis Server                       Client B
   │                                   │                                │
   ├─── WATCH account:100 ────────────►│ (Registers Client A to key)    │
   │                                   │                                │
   │                                   │◄─── SET account:100 50 ────────┤
   │                                   │    (Key marked as DIRTY!)      │
   │                                   │                                │
   ├─── MULTI                          │                                │
   ├─── SET account:100 90 (QUEUED)    │                                │
   ├─── EXEC ─────────────────────────►│                                │
   │                                   │ Check: Is account:100 dirty?   │
   │                                   │ YES! Transaction ABORTED.      │
   │◄── Returns (nil) ─────────────────┤                                │
```

* If `EXEC` returns `(nil)`, the client knows a concurrent modification occurred and retries the entire sequence in an application loop.

---

## 4. `WATCH` vs. Lua Scripts: The Senior Evolution

| Feature | `WATCH` / `MULTI` / `EXEC` | Lua Script (`EVAL`) |
| :--- | :--- | :--- |
| **Network Round Trips** | **Multiple RTTs** (WATCH $\to$ GET $\to$ MULTI/EXEC $\to$ retry loop) | **1 RTT** (Entire logic sent to Redis server once) |
| **Contention Behavior** | Under high concurrency, retries cause high failure rates and network churn. | Zero retries needed: executes atomically on the server. |
| **Recommendation** | Legacy; simple optimistic locks. | **Industry standard for distributed atomic operations** (Rate limiters, safe lock release). |

---

## 5. SDE-2 Concurrency Race Condition Bug Hunt

```java
// BUGGY CHECK-THEN-ACT ANTI-PATTERN
public void deductInventory(String productId, int quantity) {
    Integer currentStock = (Integer) redisTemplate.opsForValue().get("stock:" + productId);
    if (currentStock != null && currentStock >= quantity) {
        redisTemplate.opsForValue().decrement("stock:" + productId, quantity);
    } else {
        throw new OutOfStockException("Sold out!");
    }
}
```
* **The Race Condition:** If `stock = 1`, 50 threads read `currentStock = 1` simultaneously. All 50 threads pass the `if` check. All 50 threads issue `decrement()`. The inventory drops to $-49$ (overselling).
* **The Pure Atomic Fix:** Flip the logic—decrement first, evaluate the atomic result!
  ```java
  Long remaining = redisTemplate.opsForValue().decrement("stock:" + productId, quantity);
  if (remaining < 0) {
      redisTemplate.opsForValue().increment("stock:" + productId, quantity); // Compensate
      throw new OutOfStockException("Sold out!");
  }
  ```
