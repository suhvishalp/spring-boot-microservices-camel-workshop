-- D6-S2 Lab 2 · one token bucket per client, kept in Redis and changed in one step.
--
-- A bucket holds at most `capacity` tokens and is refilled at `rate` tokens per second. A request takes one
-- token, or is refused when there is none. Redis runs a Lua script as ONE command: two gateway instances (or
-- two threads of one) that look at the same bucket at the same moment cannot both take its last token.
--
-- KEYS[1]  the client's bucket: a hash with the tokens left and the instant (ms) at which they were counted
-- ARGV[1]  rate: tokens per second
-- ARGV[2]  capacity: the burst a client may send at once
-- returns  { 1 if allowed else 0, whole tokens left, ms until there is a token again (0 if allowed) }
local rate = tonumber(ARGV[1])
local capacity = tonumber(ARGV[2])

-- Redis's clock, not the gateway's: every gateway instance counts on the same one.
local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)

local bucket = redis.call('HMGET', KEYS[1], 'tokens', 'at')
local tokens = tonumber(bucket[1])
local at = tonumber(bucket[2])
if tokens == nil or at == nil then
  tokens = capacity
  at = now
end

-- Refill for the time that has passed, never above the capacity.
tokens = math.min(capacity, tokens + math.max(0, now - at) * rate / 1000)

local allowed = 0
local wait = 0
if tokens >= 1 then
  tokens = tokens - 1
  allowed = 1
else
  wait = math.ceil((1 - tokens) * 1000 / rate)
end

redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'at', tostring(now))
-- A full bucket is the same as no bucket: the key goes away once it would have refilled, plus a second.
redis.call('PEXPIRE', KEYS[1], math.ceil(capacity * 1000 / rate) + 1000)

return { allowed, math.floor(tokens), wait }
