package com.shopcentral.catalog.feed.infrastructure;

import org.apache.camel.builder.RouteBuilder;
import org.springframework.stereotype.Component;

/**
 * The first Camel route of ShopCentral (D7-S1 Lab 1), and the smallest: every thirty seconds it looks at the
 * feed folders and says what is in them, when that has changed.
 *
 * <p>The words, in this one route:
 * <ul>
 *   <li>The <strong>CamelContext</strong> is Camel's container, as the ApplicationContext is Spring's. Spring
 *       Boot creates one, finds every {@code RouteBuilder} bean (this class is a {@code @Component}) and calls
 *       {@link #configure()} once, at start-up: the method does not run per message, it describes.</li>
 *   <li>A <strong>route</strong> is what is described between one {@code from} and the end, with an id.</li>
 *   <li>An <strong>endpoint</strong> is where messages come from or go to, named by a URI:
 *       {@code timer:feed-inbox?period=30s}. The part before the colon names the <strong>component</strong>,
 *       the factory of such endpoints: {@code timer}, {@code file}, {@code bean}, {@code log}, and later
 *       {@code activemq6}, {@code kafka} and {@code http}.</li>
 *   <li>An <strong>exchange</strong> is what travels along a route: one message (a body and headers), an id,
 *       and properties of the trip. The timer makes a new one each time it fires; its body is empty.</li>
 * </ul>
 */
@Component
public class FeedInboxStatusRoute extends RouteBuilder {

    public static final String ROUTE_ID = "feed-inbox-status";

    private final FeedInbox inbox;

    public FeedInboxStatusRoute(FeedInbox inbox) {
        this.inbox = inbox;
    }

    @Override
    public void configure() {
        // {{...}} is a property placeholder: Camel asks Spring's Environment, so the value comes from wherever
        // Spring Boot gets its configuration: here config-repo/catalog-service.yml, through the config server.
        // includeMetadata: the timer then notes on the exchange how often it has fired (a property of the
        // exchange, CamelTimerCounter); without it the exchange is as empty as it can be.
        from("timer:feed-inbox?period={{shopcentral.feed.status-period}}&includeMetadata=true")
                .routeId(ROUTE_ID)
                // Lab 2, a Spring bean as a transformation: Camel calls the method, and what it returns is the
                // new body. The bean has no Camel type in it.
                .bean(inbox, "status")
                // Lab 2, a processor: it has the whole exchange, and here it may end it.
                .process(new OnlyWhenChanged())
                // ${...} is the Simple language: a small expression language over the exchange.
                .log("Feed inbox ${body} (check ${exchangeProperty.CamelTimerCounter}, exchange ${exchangeId})");
    }
}
