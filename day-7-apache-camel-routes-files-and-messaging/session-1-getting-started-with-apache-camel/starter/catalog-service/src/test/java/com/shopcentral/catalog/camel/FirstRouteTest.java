package com.shopcentral.catalog.camel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;

import com.shopcentral.catalog.feed.infrastructure.FeedInbox;
import com.shopcentral.catalog.feed.infrastructure.FeedInboxStatusRoute;
import com.shopcentral.catalog.testing.CatalogServiceTest;
import com.shopcentral.testing.Http;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.Route;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.timer.TimerComponent;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

/**
 * D7-S1 Lab 1 · Camel and enterprise integration: the first route in a Spring Boot service, and the words:
 * context, route, endpoint, component, exchange. The route is {@code FeedInboxStatusRoute}.
 */
@Disabled("enable in Lab 1")
@CatalogServiceTest
class FirstRouteTest {

    @Autowired
    CamelContext camel;
    @Autowired
    ProducerTemplate template;
    @LocalServerPort
    int port;

    /** The starter made the context, found the RouteBuilder bean and started what it describes. */
    @Test
    void springBootMadeACamelContextAndStartedOurRoute() {
        assertThat(camel.isStarted()).isTrue();
        assertThat(camel.getVersion()).startsWith("4.");

        Route route = camel.getRoute(FeedInboxStatusRoute.ROUTE_ID);
        assertThat(route).isNotNull();
        assertThat(camel.getRouteController().getRouteStatus(FeedInboxStatusRoute.ROUTE_ID))
                .isEqualTo(ServiceStatus.Started);
    }

    /** {@code timer:feed-inbox?period=...}: the scheme names the component, the component makes the endpoint. */
    @Test
    void aRouteStartsAtAnEndpointAndAnEndpointBelongsToAComponent() {
        Route route = camel.getRoute(FeedInboxStatusRoute.ROUTE_ID);

        assertThat(route.getEndpoint().getEndpointUri()).startsWith("timer://feed-inbox?").contains("period=");
        assertThat(camel.getComponent("timer")).isInstanceOf(TimerComponent.class);
        // TODO(lab-3.3) the components are made when a route first uses them: from Lab 3 the context has
        //               "bean" and "file" too; add them to this list
        assertThat(camel.getComponentNames()).contains("timer");
    }

    /**
     * Each time a timer fires, a new exchange travels along its route. A route of the test's own, added to the
     * running context: a timer every 100 ms into a mock endpoint, which keeps what arrives.
     */
    @Test
    void aTimerMakesANewExchangeEveryPeriod() throws Exception {
        camel.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("timer:first-route-test?period=100&includeMetadata=true").routeId("first-route-test")
                        .to("mock:first-route-test");
            }
        });
        MockEndpoint ticks = camel.getEndpoint("mock:first-route-test", MockEndpoint.class);
        try {
            await().atMost(Duration.ofSeconds(10)).until(() -> ticks.getExchanges().size() >= 3);

            List<Exchange> exchanges = List.copyOf(ticks.getExchanges()).subList(0, 3);
            assertThat(exchanges).extracting(Exchange::getExchangeId).doesNotHaveDuplicates();
            assertThat(exchanges).extracting(exchange -> exchange.getFromRouteId()).containsOnly("first-route-test");
            // The timer's counter is a property of the exchange (of the trip), not a header of the message,
            // and the message it starts with has no body.
            assertThat(exchanges).extracting(exchange -> exchange.getProperty(Exchange.TIMER_COUNTER, Long.class))
                    .containsExactly(1L, 2L, 3L);
            assertThat(exchanges.get(0).getMessage().getBody()).isNull();
        } finally {
            camel.getRouteController().stopRoute("first-route-test");
            camel.removeRoute("first-route-test");
        }
    }

    /** An exchange can be sent by hand too: to any endpoint, here the bean component's. */
    @Test
    void aProducerTemplateSendsAMessageToAnEndpointAndGetsTheAnswer() {
        Object answer = template.requestBody("bean:feedInbox?method=status", (Object) null);

        assertThat(answer).isInstanceOf(FeedInbox.Status.class);
        assertThat(answer.toString()).startsWith("target/feeds/inbox: ");
    }

    /** What the context runs can be read from outside: Camel's Actuator endpoint. */
    @Test
    void actuatorListsTheRoutes() {
        JsonNode routes = new Http(port).get("/actuator/camelroutes").body();

        assertThat(routes.findValuesAsString("id")).contains(FeedInboxStatusRoute.ROUTE_ID);
        assertThat(routes.toString()).contains("\"status\":\"Started\"");
    }
}
