-- SPEC 9.4.1: 저장된 ts_event_ms보다 새로운 상태만 반영한다(멱등).
-- KEYS[1]=ac:{icao24}, KEYS[2]=geo:aircraft, KEYS[3]=seen:aircraft
-- ARGV[1]=ts, ARGV[2]=icao24, ARGV[3]=lon, ARGV[4]=lat, ARGV[5]=geoFlag(1/0), ARGV[6..]=field,value,...
local cur = redis.call('HGET', KEYS[1], 'ts_event_ms')
if cur and tonumber(cur) >= tonumber(ARGV[1]) then return 0 end
redis.call('DEL', KEYS[1])  -- 이번 상태에 없는 필드를 남기지 않는다(D19)
redis.call('HSET', KEYS[1], unpack(ARGV, 6))
if ARGV[5] == '1' then
  redis.call('GEOADD', KEYS[2], ARGV[3], ARGV[4], ARGV[2])
else
  redis.call('ZREM', KEYS[2], ARGV[2])
end
redis.call('ZADD', KEYS[3], ARGV[1], ARGV[2])
return 1
