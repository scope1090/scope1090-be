local cur = redis.call('HGET', KEYS[1], 'ts_event_ms')
if cur and tonumber(cur) >= tonumber(ARGV[1]) then return 0 end
redis.call('DEL', KEYS[1])
redis.call('HSET', KEYS[1], unpack(ARGV, 6))
if ARGV[5] == '1' then
  redis.call('GEOADD', KEYS[2], ARGV[3], ARGV[4], ARGV[2])
else
  redis.call('ZREM', KEYS[2], ARGV[2])
end
redis.call('ZADD', KEYS[3], ARGV[1], ARGV[2])
return 1
