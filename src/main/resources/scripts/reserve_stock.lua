-- Atomically reserve one unit of stock for a user.
-- KEYS[1] = stock key, KEYS[2] = buyers key, ARGV[1] = userId
-- Returns remaining stock (>= 0), or:
--   -1 sold out, -2 user already purchased, -3 sale not initialised
local stock = redis.call('GET', KEYS[1])
if not stock then return -3 end
if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then return -2 end
if tonumber(stock) <= 0 then return -1 end
redis.call('DECR', KEYS[1])
redis.call('SADD', KEYS[2], ARGV[1])
return tonumber(stock) - 1
