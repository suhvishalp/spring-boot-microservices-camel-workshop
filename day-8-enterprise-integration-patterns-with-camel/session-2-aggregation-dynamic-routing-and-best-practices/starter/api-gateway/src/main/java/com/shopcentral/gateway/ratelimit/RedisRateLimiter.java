package com.shopcentral.gateway.ratelimit;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * D6-S2 Lab 2 · A token bucket per client, in Redis ({@code ratelimit/token-bucket.lua}).
 *
 * <p><strong>Why Redis and not a map in the gateway.</strong> With two gateway instances behind a load
 * balancer, a bucket in each would let a client through at twice the rate, and a restart would refill every
 * bucket. In Redis there is one bucket per client, whichever instance asks. (order-service's rate limiter of
 * D5-S1 is in memory: one bucket for all callers of one instance. This is the other kind.)
 *
 * <p><strong>Redis down: fail open.</strong> The limit protects the services from one client's flood; it is
 * not what makes the shop correct. When Redis does not answer, the request passes, a warning is logged, and
 * for {@code redis-pause} Redis is not asked again: a dead Redis costs one timeout per pause, not one per
 * request. Failing closed would turn the loss of a helper into the loss of the shop.
 *
 * <p>(Spring Cloud Gateway has a ready-made {@code RequestRateLimiter} filter with a Redis limiter. It exists
 * only for the reactive gateway; this class is its algorithm for the servlet one.)
 */
@Component
public class RedisRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);

    /**
     * The answer for one request.
     *
     * @param remaining  whole tokens left in the bucket, or -1 when the request was not counted
     * @param retryAfter how long until there is a token again; zero when the request is allowed
     */
    public record Decision(boolean allowed, long remaining, Duration retryAfter) {

        static final Decision NOT_COUNTED = new Decision(true, -1, Duration.ZERO);
    }

    private final StringRedisTemplate redis;
    private final RateLimitProperties properties;
    private final RedisScript<List<Long>> script;
    /** {@link System#nanoTime()} until which Redis is not asked. */
    private final AtomicLong pausedUntil = new AtomicLong(System.nanoTime());

    @SuppressWarnings({"unchecked", "rawtypes"})
    public RedisRateLimiter(StringRedisTemplate redis, RateLimitProperties properties) {
        this.redis = redis;
        this.properties = properties;
        DefaultRedisScript<List> tokenBucket = new DefaultRedisScript<>();
        tokenBucket.setLocation(new ClassPathResource("ratelimit/token-bucket.lua"));
        tokenBucket.setResultType(List.class);
        this.script = (RedisScript) tokenBucket;
    }

    /** Takes one token from this client's bucket, if there is one. */
    public Decision tryTake(String client) {
        if (!properties.isEnabled() || System.nanoTime() - pausedUntil.get() < 0) {
            return Decision.NOT_COUNTED;
        }
        try {
            List<Long> answer = redis.execute(script, List.of(properties.getKeyPrefix() + client),
                    Integer.toString(properties.getReplenishRate()),
                    Integer.toString(properties.getBurstCapacity()));
            if (answer == null || answer.size() != 3) {
                throw new IllegalStateException("unexpected answer from the token bucket script: " + answer);
            }
            return new Decision(answer.get(0) == 1L, answer.get(1), Duration.ofMillis(answer.get(2)));
        } catch (RuntimeException redisFailed) {
            pausedUntil.set(System.nanoTime() + properties.getRedisPause().toNanos());
            log.warn("Rate limit NOT applied: Redis did not answer ({}). Every request passes uncounted for {} s",
                    redisFailed.getMessage(), properties.getRedisPause().toSeconds());
            return Decision.NOT_COUNTED;
        }
    }

    /** Ask Redis again with the next request, whatever happened before. For tests, and after Redis is back. */
    public void resume() {
        pausedUntil.set(System.nanoTime());
    }
}
