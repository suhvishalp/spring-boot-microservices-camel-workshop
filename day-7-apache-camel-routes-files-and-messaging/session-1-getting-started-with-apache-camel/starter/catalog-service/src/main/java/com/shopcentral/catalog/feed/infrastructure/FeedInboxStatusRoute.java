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

    // TODO(lab-2.2) a field and a constructor: Spring hands this route the bean FeedInbox

    @Override
    public void configure() {
        // TODO(lab-1.1) the first route: from a timer endpoint, with the id ROUTE_ID, to one log line
        // TODO(lab-2.3) two steps between the timer and the log line: the bean FeedInbox, then the processor
        //               OnlyWhenChanged; and the log line says what the bean answered
    }
}
