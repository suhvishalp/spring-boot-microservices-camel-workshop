package com.shopcentral.gateway.ratelimit;

import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.shopcentral.gateway.testing.GatewayTest;
import com.shopcentral.gateway.testing.Services;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * D6-S2 Lab 2 · Rate limiting with Redis. Every client has a token bucket in Redis; in these tests it holds
 * four tokens and gets one back per second (ten and five a second in the configuration repository). Redis is
 * the tests' own, in a container.
 */
@Disabled("enable in Lab 2")
@GatewayTest
class RateLimitTest {

    @LocalServerPort
    int port;
    @Autowired
    RateLimitProperties limits;
    @Autowired
    RedisRateLimiter limiter;
    @Autowired
    StringRedisTemplate redis;
    Http http;
    /** A client of this test's own: its bucket is full and nobody else takes from it. */
    String client;

    @BeforeEach
    void aSmallBucket() {
        http = new Http(port);
        Services.reset();
        client = "t-" + UUID.randomUUID().toString().substring(0, 8);
        limits.setBurstCapacity(4);
        limits.setReplenishRate(1);
        limiter.resume();
    }

    @AfterEach
    void aBigOneAgain() {
        limits.setBurstCapacity(100_000);
        limits.setReplenishRate(100_000);
    }

    @Test
    void aClientMaySendItsBurstAndIsThenRefusedWith429AndRetryAfter() {
        List<Http.Answer> answers = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            answers.add(http.get("/api/products", Map.of("X-Client-Id", client)));
        }

        assertThat(answers.subList(0, 4)).allSatisfy(answer -> assertThat(answer.status()).isEqualTo(200));
        assertThat(answers.subList(0, 4)).extracting(answer -> answer.header("X-RateLimit-Remaining"))
                .containsExactly("3", "2", "1", "0");
        List<Http.Answer> refused = answers.stream().filter(answer -> answer.status() == 429).toList();
        // The fifth to seventh; one more may pass if a second went by and a token came back.
        assertThat(refused).hasSizeGreaterThanOrEqualTo(2).allSatisfy(answer -> {
            assertThat(answer.header("Retry-After")).isEqualTo("1");
            assertThat(answer.header("Content-Type")).isEqualTo("application/problem+json");
            assertThat(answer.body().get("type").asString()).endsWith("/problems/too-many-requests");
            assertThat(answer.body().get("requestId").asString()).isNotBlank();
        });
        // What was refused never reached a service.
        Services.CATALOG.verify(7 - refused.size(), getRequestedFor(urlEqualTo("/api/products")));
    }

    @Test
    void theBucketIsRefilledAtTheRate() throws Exception {
        for (int i = 0; i < 4; i++) {
            http.get("/api/products", Map.of("X-Client-Id", client));
        }
        assertThat(http.get("/api/products", Map.of("X-Client-Id", client)).status()).isEqualTo(429);

        Thread.sleep(1100);       // one token a second

        assertThat(http.get("/api/products", Map.of("X-Client-Id", client)).status()).isEqualTo(200);
        assertThat(http.get("/api/products", Map.of("X-Client-Id", client)).status()).isEqualTo(429);
    }

    @Test
    void everyClientHasABucketOfItsOwn() {
        for (int i = 0; i < 5; i++) {
            http.get("/api/products", Map.of("X-Client-Id", client));
        }

        assertThat(http.get("/api/products", Map.of("X-Client-Id", client)).status()).isEqualTo(429);
        assertThat(http.get("/api/products", Map.of("X-Client-Id", client + "-other")).status()).isEqualTo(200);
    }

    /** The bucket is a key in Redis, with a time to live: a client who stays away costs no memory. */
    @Test
    void theBucketIsAKeyInRedisThatExpires() {
        http.get("/api/products", Map.of("X-Client-Id", client));

        String key = "shopcentral:rate:client:" + client;
        assertThat(redis.opsForHash().get(key, "tokens")).isEqualTo("3");
        assertThat(redis.getExpire(key)).isBetween(1L, 5L);
    }

    /**
     * Why Redis: a second limiter, as a second gateway instance would have one, counts against the same
     * bucket. With a bucket in each instance's memory, two instances would allow twice as much.
     */
    @Test
    void twoGatewayInstancesShareOneBucket() {
        RedisRateLimiter secondInstance = new RedisRateLimiter(redis, limits);
        int allowed = 0;
        for (int i = 0; i < 4; i++) {
            allowed += limiter.tryTake("client:" + client).allowed() ? 1 : 0;
            allowed += secondInstance.tryTake("client:" + client).allowed() ? 1 : 0;
        }

        assertThat(allowed).isEqualTo(4);
    }

    /** A preflight is answered by the CORS filter before the limiter, and Actuator is not the shop's API. */
    @Test
    void preflightsAndActuatorCostNoToken() {
        for (int i = 0; i < 6; i++) {
            assertThat(http.options("/api/orders", Map.of("Origin", "http://localhost:3000",
                    "Access-Control-Request-Method", "POST", "X-Client-Id", client)).status()).isEqualTo(200);
            assertThat(http.get("/actuator/health", Map.of("X-Client-Id", client)).status()).isEqualTo(200);
        }

        assertThat(http.get("/api/products", Map.of("X-Client-Id", client)).header("X-RateLimit-Remaining"))
                .isEqualTo("3");
    }

    /** A setter-based properties bean: the limit can change while the gateway runs (a refresh does this). */
    @Test
    void theLimitCanBeSwitchedOffWhileTheGatewayRuns() {
        limits.setEnabled(false);
        try {
            for (int i = 0; i < 8; i++) {
                Http.Answer answer = http.get("/api/products", Map.of("X-Client-Id", client));
                assertThat(answer.status()).isEqualTo(200);
                assertThat(answer.header("X-RateLimit-Remaining")).isNull();
            }
        } finally {
            limits.setEnabled(true);
        }
    }
}
