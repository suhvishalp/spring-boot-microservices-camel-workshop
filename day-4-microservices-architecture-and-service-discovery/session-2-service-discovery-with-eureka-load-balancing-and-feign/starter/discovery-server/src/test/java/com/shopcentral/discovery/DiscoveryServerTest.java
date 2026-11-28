package com.shopcentral.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * D4-S2 Lab 1 · the discovery server with {@code @EnableEurekaServer}, and D4-S2 Lab 5 · heartbeats and lease
 * expiry. The registry is driven here with its REST API alone, the four requests every Eureka client makes:
 * register (POST), renew (PUT), cancel (DELETE), read (GET).
 *
 * <p>The timings are a tenth of the classroom's: eviction every half second, no self-preservation.
 */
@Disabled("enable in Lab 1")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "eureka.server.eviction-interval-timer-in-ms=500",
        "eureka.server.response-cache-update-interval-ms=200",
        "eureka.server.enable-self-preservation=false"})
class DiscoveryServerTest {

    @LocalServerPort
    int port;
    final HttpClient http = HttpClient.newHttpClient();

    @Test
    void theServerHasADashboardForPeopleAndARestApiForServices() throws Exception {
        assertThat(get("/").body()).contains("Eureka");
        HttpResponse<String> registry = get("/eureka/apps");
        assertThat(registry.statusCode()).isEqualTo(200);
        assertThat(registry.body()).contains("\"applications\"");
    }

    @Test
    void itDoesNotRegisterWithItself() throws Exception {
        assertThat(get("/eureka/apps/DISCOVERY-SERVER").statusCode()).isEqualTo(404);
    }

    @Test
    void anInstanceRegistersWithAPostAndIsListedUnderItsServiceName() throws Exception {
        assertThat(register("lab-catalog", "lab-catalog:8081", 8081, 30).statusCode()).isEqualTo(204);

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(get("/eureka/apps/LAB-CATALOG").body())
                        .contains("\"instanceId\":\"lab-catalog:8081\"", "\"status\":\"UP\""));
        assertThat(get("/eureka/apps").body()).contains("LAB-CATALOG");
        cancel("lab-catalog", "lab-catalog:8081");
    }

    @Test
    void aHeartbeatIsAPutThatRenewsTheLeaseAndAnUnknownInstanceIsToldToRegister() throws Exception {
        register("lab-pricing", "lab-pricing:8082", 8082, 30);

        assertThat(send("PUT", "/eureka/apps/LAB-PRICING/lab-pricing:8082", null).statusCode()).isEqualTo(200);
        assertThat(send("PUT", "/eureka/apps/LAB-PRICING/nobody:1", null).statusCode()).isEqualTo(404);
        cancel("lab-pricing", "lab-pricing:8082");
    }

    /** A proper shutdown: the instance says goodbye and is gone at once. */
    @Disabled("enable in Lab 5")
    @Test
    void aCancelIsADeleteAndTheInstanceIsGoneWithoutWaitingForAnything() throws Exception {
        register("lab-order", "lab-order:8083", 8083, 30);

        assertThat(cancel("lab-order", "lab-order:8083").statusCode()).isEqualTo(200);

        assertThat(get("/eureka/apps/LAB-ORDER/lab-order:8083").statusCode()).isEqualTo(404);
    }

    /**
     * A crash: no goodbye, and no more heartbeats. The lease is for one second; the server evicts the
     * instance once the lease has expired and the eviction task has come round.
     */
    @Disabled("enable in Lab 5")
    @Test
    void anInstanceThatStopsRenewingIsEvictedWhenItsLeaseHasExpired() throws Exception {
        register("lab-inventory", "lab-inventory:8084", 8084, 1);
        assertThat(get("/eureka/apps/LAB-INVENTORY/lab-inventory:8084").statusCode()).isEqualTo(200);

        long started = System.currentTimeMillis();
        Awaitility.await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(200)).untilAsserted(() ->
                assertThat(get("/eureka/apps/LAB-INVENTORY/lab-inventory:8084").statusCode()).isEqualTo(404));

        // Never before the lease is over.
        assertThat(System.currentTimeMillis() - started).isGreaterThanOrEqualTo(1_000);
    }

    /** As long as heartbeats arrive, the same short lease never expires. */
    @Disabled("enable in Lab 5")
    @Test
    void anInstanceThatKeepsRenewingStays() throws Exception {
        register("lab-renewing", "lab-renewing:9000", 9000, 1);

        for (int beat = 0; beat < 8; beat++) {
            Thread.sleep(400);
            assertThat(send("PUT", "/eureka/apps/LAB-RENEWING/lab-renewing:9000", null).statusCode())
                    .as("heartbeat " + beat).isEqualTo(200);
        }
        cancel("lab-renewing", "lab-renewing:9000");
    }

    private HttpResponse<String> register(String service, String instanceId, int instancePort, int leaseSeconds)
            throws Exception {
        return send("POST", "/eureka/apps/" + service.toUpperCase(), """
                {"instance": {
                   "instanceId": "%s", "app": "%s", "hostName": "localhost", "ipAddr": "127.0.0.1",
                   "vipAddress": "%s", "status": "UP",
                   "port": {"$": %d, "@enabled": "true"},
                   "dataCenterInfo": {"@class": "com.netflix.appinfo.InstanceInfo$DefaultDataCenterInfo",
                                      "name": "MyOwn"},
                   "leaseInfo": {"renewalIntervalInSecs": 1, "durationInSecs": %d}}}"""
                .formatted(instanceId, service.toUpperCase(), service, instancePort, leaseSeconds));
    }

    private HttpResponse<String> cancel(String service, String instanceId) throws Exception {
        return send("DELETE", "/eureka/apps/" + service.toUpperCase() + "/" + instanceId, null);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return send("GET", path, null);
    }

    private HttpResponse<String> send(String method, String path, String json) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", path.equals("/") ? "text/html" : "application/json")
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) {
            request.header("Content-Type", "application/json");
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
