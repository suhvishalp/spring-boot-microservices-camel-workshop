package com.shopcentral.catalog.feed.infrastructure;

import java.util.Objects;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;

/**
 * A Camel {@link Processor}: one method that is handed the whole {@link Exchange}, so it can read and change
 * the body, the headers and the exchange itself (D7-S1 Lab 2). A bean that is called from a route sees the
 * body; a processor sees everything, and pays for it by depending on Camel.
 *
 * <p>This one remembers the last body it saw. When the new one is equal it stops the exchange where it is, so
 * that the steps behind it do not run: the status of the inbox is logged when it changes, not every thirty
 * seconds. Otherwise it notes in a header what the body was before.
 */
public class OnlyWhenChanged implements Processor {

    /** The header the previous body is put into; absent on the first exchange. */
    public static final String PREVIOUS = "previousBody";

    private Object last;

    @Override
    public synchronized void process(Exchange exchange) {
        Object body = exchange.getMessage().getBody();
        if (Objects.equals(body, last)) {
            exchange.setRouteStop(true);
            return;
        }
        if (last != null) {
            exchange.getMessage().setHeader(PREVIOUS, last);
        }
        last = body;
    }
}
