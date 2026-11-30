package com.shopcentral.catalog.feed.infrastructure;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;

/**
 * A feed file is not an HTTP request: nobody gave it a request id. This processor makes one per file,
 * {@code feed-<file name>-<time>}, and keeps it in the header {@code requestId} of the message.
 *
 * <p>Until D8-S1 it also put the id into the logging context (MDC) of the thread, and the route took it out
 * again when it was done. From D8-S2 that is Camel's job: with {@code camel-mdc} and
 * {@code camel.mdc.custom-exchange-headers: requestId} (the configuration repository), Camel puts the header
 * into the logging context around every step, on whichever thread the step runs. So every log line of the
 * import, the importer's own and the aggregator's included, starts with the id, like the lines of a request do.
 */
public class FeedFileRequestId implements Processor {

    /** The message header the id travels in; also the key in the logging context. */
    public static final String HEADER = "requestId";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmmss");

    @Override
    public void process(Exchange exchange) {
        String file = exchange.getMessage().getHeader(Exchange.FILE_NAME_ONLY, "file", String.class);
        String name = file.replaceFirst("\\.[^.]*$", "").replaceAll("[^A-Za-z0-9._-]", "_");
        exchange.getMessage().setHeader(HEADER, "feed-" + (name.length() > 40 ? name.substring(0, 40) : name)
                + "-" + LocalTime.now().format(TIME));
    }
}
