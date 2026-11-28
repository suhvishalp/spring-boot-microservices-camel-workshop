package com.shopcentral.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ServerSocket;

import com.shopcentral.gateway.testing.GatewayTest;
import com.shopcentral.gateway.testing.Services;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * D6-S2 Lab 2 · Redis is down: the rate limiter fails open. A gateway of its own, whose Redis is a port nobody
 * listens on, with a bucket of two tokens: it would refuse the third request if it could count.
 */
@Disabled("enable in Lab 2")
@GatewayTest
@ExtendWith(OutputCaptureExtension.class)
class RedisDownTest {

    @DynamicPropertySource
    static void noRedis(DynamicPropertyRegistry registry) throws IOException {
        int nobodyListens;
        try (ServerSocket socket = new ServerSocket(0)) {
            nobodyListens = socket.getLocalPort();
        }
        registry.add("spring.data.redis.port", () -> nobodyListens);
        registry.add("shopcentral.gateway.rate-limit.burst-capacity", () -> 2);
        registry.add("shopcentral.gateway.rate-limit.replenish-rate", () -> 1);
    }

    @LocalServerPort
    int port;
    Http http;

    @BeforeEach
    void client() {
        http = new Http(port);
        Services.reset();
    }

    @Test
    void withoutRedisEveryRequestPassesUncountedAndTheGatewaySaysSoOnce(CapturedOutput output) {
        for (int i = 0; i < 6; i++) {
            Http.Answer answer = http.get("/api/products");
            assertThat(answer.status()).isEqualTo(200);
            assertThat(answer.header("X-RateLimit-Remaining")).isNull();
        }

        // One warning, then a pause in which Redis is not asked: not one timeout per request.
        assertThat(output.getOut().lines().filter(line -> line.contains("Rate limit NOT applied"))).hasSize(1);
    }

    /** The gateway works without Redis, so its health must not say otherwise. */
    @Test
    void theGatewayIsStillUp() {
        assertThat(http.get("/actuator/health").body().get("status").asString()).isEqualTo("UP");
    }
}
