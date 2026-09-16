-- KEYS[1]: Lock key (e.g., lock:order:100)
-- ARGV[1]: Client's unique token (e.g., UUID + ThreadID)

-- Atomically verify ownership before deleting
if redis.call("get", KEYS[1]) == ARGV[1] then
    return redis.call("del", KEYS[1])
else
    return 0
end
