-- KEYS[1]: Rate limit tracking key (e.g., ratelimit:user:100)
-- ARGV[1]: Current Unix epoch timestamp in milliseconds
-- ARGV[2]: Sliding window duration in milliseconds (e.g., 60000 for 1 minute)
-- ARGV[3]: Maximum permitted requests within the window (e.g., 10)

local key = KEYS[1]
local now = tonumber(ARGV[1])
local window = tonumber(ARGV[2])
local limit = tonumber(ARGV[3])
local clearBefore = now - window

-- 1. Remove expired entries outside the rolling window
redis.call('ZREMRANGEBYSCORE', key, 0, clearBefore)

-- 2. Check current request count in the window
local currentRequests = redis.call('ZCARD', key)

if currentRequests < limit then
    -- 3. Allowed: record this request timestamp
    redis.call('ZADD', key, now, now)
    -- 4. Set TTL to auto-evict when inactive
    redis.call('PEXPIRE', key, window)
    return 1
else
    -- 5. Rejected: rate limit exceeded
    return 0
end
