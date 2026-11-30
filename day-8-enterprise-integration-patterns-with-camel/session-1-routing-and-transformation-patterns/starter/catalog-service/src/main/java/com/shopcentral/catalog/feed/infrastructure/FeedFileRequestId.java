package com.shopcentral.catalog.feed.infrastructure;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import com.shopcentral.starter.RequestIdFilter;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.slf4j.MDC;

/**
 * A feed file is not an HTTP request: nobody gave it a request id, and no filter put one into the logging
 * context. This processor makes one per file, {@code feed-<file name>-<time>}, keeps it in a header of the
 * message and puts it into the logging context (MDC) of the thread that runs the route, so that every log line
 * of the import, the importer's own included, starts with it, like the lines of a request do.
 */
public class FeedFileRequestId implements Processor {

    /** The message header the id travels in. */
    public static final String HEADER = "requestId";

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmmss");

    @Override
    public void process(Exchange exchange) {
        String file = exchange.getMessage().getHeader(Exchange.FILE_NAME_ONLY, "file", String.class);
        String name = file.replaceFirst("\\.[^.]*$", "").replaceAll("[^A-Za-z0-9._-]", "_");
        String id = "feed-" + (name.length() > 40 ? name.substring(0, 40) : name) + "-"
                + LocalTime.now().format(TIME);
        exchange.getMessage().setHeader(HEADER, id);
        MDC.put(RequestIdFilter.MDC_KEY, id);
    }

    /** Takes the id out of the logging context again; the thread goes back to polling the folder. */
    public static void clear(Exchange exchange) {
        MDC.remove(RequestIdFilter.MDC_KEY);
    }
}
