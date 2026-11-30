package com.shopcentral.gateway.ratelimit;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code shopcentral.gateway.rate-limit.*}. A class with setters: the limits are settings somebody will want
 * to change while the gateway runs, and a refresh binds this bean again (D5-S2).
 */
@ConfigurationProperties("shopcentral.gateway.rate-limit")
public class RateLimitProperties {

    /** Off: no request is counted and Redis is never asked. */
    private boolean enabled = true;
    /** Tokens a client's bucket gets back per second: the rate a client can keep up for ever. */
    private int replenishRate = 5;
    /** The size of the bucket: how many requests a client may send at once before the rate applies. */
    private int burstCapacity = 10;
    /** In front of every key in Redis, so that the buckets can be found: {@code KEYS shopcentral:rate:*}. */
    private String keyPrefix = "shopcentral:rate:";
    /** After a failure of Redis, how long every request passes uncounted before Redis is asked again. */
    private Duration redisPause = Duration.ofSeconds(10);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getReplenishRate() {
        return replenishRate;
    }

    public void setReplenishRate(int replenishRate) {
        this.replenishRate = replenishRate;
    }

    public int getBurstCapacity() {
        return burstCapacity;
    }

    public void setBurstCapacity(int burstCapacity) {
        this.burstCapacity = burstCapacity;
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    public void setKeyPrefix(String keyPrefix) {
        this.keyPrefix = keyPrefix;
    }

    public Duration getRedisPause() {
        return redisPause;
    }

    public void setRedisPause(Duration redisPause) {
        this.redisPause = redisPause;
    }
}
