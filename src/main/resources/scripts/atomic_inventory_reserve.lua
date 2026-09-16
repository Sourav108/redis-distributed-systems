-- KEYS[1]: Inventory key (e.g., inventory:product:42)
-- KEYS[2]: Buyers tracking set key (e.g., buyers:product:42)
-- ARGV[1]: User ID requesting reservation
-- ARGV[2]: Quantity to reserve (e.g., 1)

local stockKey = KEYS[1]
local buyersKey = KEYS[2]
local userId = ARGV[1]
local requestedQty = tonumber(ARGV[2])

-- 1. Deduplication check: Has this user already reserved/bought?
if redis.call('SISMEMBER', buyersKey, userId) == 1 then
    return -2 -- Code -2: Already purchased / duplicate reservation
end

-- 2. Inspect available stock
local currentStock = tonumber(redis.call('get', stockKey) or '0')

if currentStock >= requestedQty then
    -- 3. Atomic reservation
    redis.call('DECRBY', stockKey, requestedQty)
    redis.call('SADD', buyersKey, userId)
    return currentStock - requestedQty -- Code >= 0: Success, returns remaining stock
else
    return -1 -- Code -1: Out of stock
end
