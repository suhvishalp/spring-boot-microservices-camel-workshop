package com.shopcentral.feedagent;

import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.model.dataformat.JsonLibrary;

/**
 * The agent's one route: a JSON feed file from the outbox folder is sent to the catalogue,
 * {@code POST /api/supplier-feeds/{supplier}}, and moved to {@code sent} when the catalogue took it.
 *
 * <p>The same shape as Day 7's file route in catalog-service, and the same DSL: a route does not know what
 * started its CamelContext. What differs is the end. There the route calls the importer, a bean of the same
 * application. Here there is no such bean: the way into the catalogue is its API, with {@code camel-http}.
 *
 * <p>No annotation and no registration: {@code Main} finds a {@code RouteBuilder} that is in the package of
 * the main class.
 */
public class FeedDeliveryRoute extends RouteBuilder {

    public static final String ROUTE_ID = "feed-delivery";

    @Override
    public void configure() {
        // The catalogue may be down for a while; a file that could not be delivered after the last attempt
        // goes to "unsent" (moveFailed), and one line says why.
        errorHandler(defaultErrorHandler()
                .maximumRedeliveries(3).redeliveryDelay(1000).useExponentialBackOff().backOffMultiplier(2)
                .retryAttemptedLogLevel(LoggingLevel.WARN)
                .logStackTrace(false).logExhaustedMessageHistory(false));

        from("file:{{agent.outbox}}?include=.*\\.json&readLock=changed"
                + "&move=../sent/${file:name}&moveFailed=../unsent/${file:name}")
                .routeId(ROUTE_ID)
                .log("Feed file ${file:name} found (${file:size} bytes)")
                // The file is {"supplier": ..., "items": [...]}; the API wants the supplier in the path and the
                // items as the body.
                .unmarshal().json(JsonLibrary.Jackson, Feed.class)
                .setHeader("supplier", simple("${body.supplier}"))
                .setHeader("items", simple("${body.items.size}"))
                .setBody(simple("${body.items}"))
                .marshal().json(JsonLibrary.Jackson)
                // camel-http sends the message's headers as HTTP headers: only what the API should see.
                .removeHeaders("Camel*")
                .setHeader(Exchange.HTTP_METHOD, constant("POST"))
                .setHeader(Exchange.CONTENT_TYPE, constant("application/json"))
                .setHeader("X-Request-Id", simple("agent-${header.supplier}-${date:now:HHmmss}"))
                .toD("{{agent.catalog-url}}/api/supplier-feeds/${header.supplier}")
                .convertBodyTo(String.class)
                .log("${header.items} item(s) of ${header.supplier} delivered under ${header.X-Request-Id}; the "
                        + "catalogue's report: ${body}");
    }
}
