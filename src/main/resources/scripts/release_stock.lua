-- Undo a reservation (compensation when the order event could not be published).
-- KEYS[1] = stock key, KEYS[2] = buyers key, ARGV[1] = userId
-- Stock is given back only if the user was still a buyer, so releasing twice is harmless.
-- Returns 1 if released, 0 if there was nothing to release.
if redis.call('SREM', KEYS[2], ARGV[1]) == 1 then
  redis.call('INCR', KEYS[1])
  return 1
end
return 0
