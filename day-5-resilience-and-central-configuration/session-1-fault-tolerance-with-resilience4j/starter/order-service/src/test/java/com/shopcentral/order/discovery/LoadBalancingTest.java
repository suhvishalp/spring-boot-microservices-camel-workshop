package com.shopcentral.order.discovery;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.http.Fault;
import com.shopcentral.order.catalog.domain.ProductLookup;
import com.shopcentral.order.pricing.domain.Pricing;
import com.shopcentral.order.testing.MySqlContainerConfiguration;
import com.shopcentral.order.testing.Upstreams;
import com.shopcentral.testing.Http;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.loadbalancer.core.RandomLoadBalancer;
import org.springframework.cloud.loadbalancer.core.ReactorLoadBalancer;
import org.springframework.cloud.loadbalancer.core.RoundRobinLoadBalancer;
import org.springframework.cloud.loadbalancer.support.LoadBalancerClientFactory;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * D4-S2 Lab 3 · client-side load balancing across two catalogue instances, and a configured rule;
 * Lab 4 · the same call through Feign; Lab 5 · what a dead instance costs.
 *
 * <p>order-service runs for real. Two WireMock servers play two instances of catalog-service and two play
 * pricing-service; a list in properties plays the registry (Spring Cloud's "simple" discovery client).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {"eureka.client.enabled=false",
        "resilience4j.retry.instances.catalog.wait-duration=20ms"})
@Import(MySqlContainerConfiguration.class)
class LoadBalancingTest {

    static final WireMockServer CATALOG_A = started();
    static final WireMockServer CATALOG_B = started();
    static final WireMockServer PRICING_A = started();
    static final WireMockServer PRICING_B = started();

    @DynamicPropertySource
    static void theRegistry(DynamicPropertyRegistry registry) {
        String instances = "spring.cloud.discovery.client.simple.instances.";
        registry.add(instances + "catalog-service[0].uri", CATALOG_A::baseUrl);
        registry.add(instances + "catalog-service[1].uri", CATALOG_B::baseUrl);
        registry.add(instances + "pricing-service[0].uri", PRICING_A::baseUrl);
        registry.add(instances + "pricing-service[1].uri", PRICING_B::baseUrl);
    }

    @LocalServerPort
    int port;
    @Autowired
    DiscoveryClient discovery;
    @Autowired
    LoadBalancerClientFactory loadBalancers;
    @Autowired
    Pricing pricing;
    @Autowired
    ProductLookup products;
    Http http;

    @BeforeEach
    void twoInstancesOfEach() {
        http = new Http(port);
        for (WireMockServer catalog : List.of(CATALOG_A, CATALOG_B)) {
            catalog.resetAll();
            // Each instance says who it is, as the real ones do (ServedByFilter of shopcentral-starter).
            catalog.stubFor(get(urlEqualTo("/api/variants/KURTA-M")).willReturn(Upstreams.json("""
                    {"sku": "KURTA-M", "name": "Size M", "productKey": "cotton-kurta",
                     "productName": "Cotton Kurta", "status": "PUBLISHED"}""")
                    .withHeader("X-Served-By", "catalog-service:" + catalog.port())));
        }
        for (WireMockServer instance : List.of(PRICING_A, PRICING_B)) {
            instance.resetAll();
            instance.stubFor(post(urlEqualTo("/api/pricing/quotes")).willReturn(Upstreams.json(
                    Upstreams.quoteJson("GBP", 0, new Upstreams.Line("BOOK-JAVA-PB", 1, 999)))));
        }
    }

    @Test
    void theRegistryKnowsTwoInstancesOfTheCatalogueUnderOneName() {
        assertThat(discovery.getInstances("catalog-service")).extracting(ServiceInstance::getPort)
                .containsExactlyInAnyOrder(CATALOG_A.port(), CATALOG_B.port());
    }

    /** Lab 3. The URL says http://catalog-service; the default rule, round robin, takes the instances in turn. */
    @Test
    void aLoadBalancedClientTakesTheTwoInstancesInTurn() {
        JsonNode answer = http.get("/api/diagnostics/catalog-instances?calls=6").body();

        List<String> servedBy = answer.get("servedBy").valueStream().map(JsonNode::asString).toList();
        assertThat(servedBy.get(0)).isNotEqualTo(servedBy.get(1));
        assertThat(servedBy).containsExactly(servedBy.get(0), servedBy.get(1), servedBy.get(0), servedBy.get(1),
                servedBy.get(0), servedBy.get(1));
        assertThat(CATALOG_A.findAll(anyRequestedFor(anyUrl()))).hasSize(3);
        assertThat(CATALOG_B.findAll(anyRequestedFor(anyUrl()))).hasSize(3);
    }

    /** Lab 4. The Feign client has a service name and no URL at all, and is balanced the same way. */
    @Test
    void theSameCallThroughFeignIsResolvedByNameAndBalancedToo() {
        JsonNode answer = http.get("/api/diagnostics/catalog-instances?calls=6&client=feign").body();

        assertThat(answer.get("client").asString()).isEqualTo("feign");
        assertThat(answer.get("failed").asInt()).isZero();
        assertThat(answer.get("servedBy").valueStream().map(JsonNode::asString).distinct())
                .containsExactlyInAnyOrder("catalog-service:" + CATALOG_A.port(),
                        "catalog-service:" + CATALOG_B.port());
        assertThat(CATALOG_A.findAll(anyRequestedFor(anyUrl()))).hasSize(3);
        assertThat(CATALOG_B.findAll(anyRequestedFor(anyUrl()))).hasSize(3);
    }

    /** Lab 3. A rule is configured per service: @LoadBalancerClient(name = "pricing-service", ...). */
    @Test
    void pricingServiceHasTheConfiguredRandomRuleAndTheCatalogueTheDefault() {
        assertThat(loadBalancers.getInstance("pricing-service", ReactorLoadBalancer.class))
                .isInstanceOf(RandomLoadBalancer.class);
        assertThat(loadBalancers.getInstance("catalog-service", ReactorLoadBalancer.class))
                .isInstanceOf(RoundRobinLoadBalancer.class);
    }

    @Test
    void theRandomRuleStillUsesBothInstances() {
        for (int quote = 0; quote < 40; quote++) {
            pricing.quote("GBP", List.of(new Pricing.Item("BOOK-JAVA-PB", 1)));
        }

        int a = PRICING_A.findAll(anyRequestedFor(anyUrl())).size();
        int b = PRICING_B.findAll(anyRequestedFor(anyUrl())).size();
        assertThat(a + b).isEqualTo(40);
        // Forty coin tosses that all land on one side: once in 550 thousand million runs.
        assertThat(a).isPositive();
        assertThat(b).isPositive();
    }

    /**
     * Lab 5. An instance has died, and the registry, or this service's copy of it, has not noticed yet: the
     * load balancer keeps giving it its turn. With two instances that is every second call.
     */
    @Test
    void aDeadInstanceThatIsStillInTheListCostsEverySecondCall() {
        CATALOG_B.stubFor(get(urlEqualTo("/api/variants/KURTA-M"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        JsonNode answer = http.get("/api/diagnostics/catalog-instances?calls=6").body();

        assertThat(answer.get("failed").asInt()).isEqualTo(3);
        assertThat(answer.get("servedBy").valueStream().map(JsonNode::asString)
                .filter(by -> by.equals("catalog-service:" + CATALOG_A.port()))).hasSize(3);
    }

    /**
     * D5-S1 Lab 3, on the same dead instance. The checkout's lookup of a SKU is retried, and a retry asks the
     * load balancer again: it gets the next instance, the one that is alive. What cost every second call above
     * now costs a short wait.
     */
    @Test
    @Disabled("enable in Lab 3")
    void withARetryTheDeadInstanceCostsAWaitAndNoFailure() {
        CATALOG_B.stubFor(get(urlEqualTo("/api/variants/KURTA-M"))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        for (int i = 0; i < 6; i++) {
            assertThat(products.bySku("KURTA-M").sku()).isEqualTo("KURTA-M");
        }
    }

    private static WireMockServer started() {
        WireMockServer server = new WireMockServer(options().dynamicPort());
        server.start();
        return server;
    }
}
