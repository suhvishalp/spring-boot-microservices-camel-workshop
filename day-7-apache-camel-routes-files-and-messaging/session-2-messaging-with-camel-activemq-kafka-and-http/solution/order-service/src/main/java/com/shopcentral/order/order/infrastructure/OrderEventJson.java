package com.shopcentral.order.order.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.shopcentral.order.order.domain.OrderPlaced;
import org.apache.camel.component.jackson.JacksonDataFormat;

/**
 * The JSON of an order event on a queue or a topic, decided once: it is exactly the JSON the REST API would
 * write for the same record.
 *
 * <pre>
 * {"orderNumber": "SC-1028", "storeKey": "in", "email": "asha@example.com",
 *  "total": {"currencyCode": "INR", "centAmount": 789412}, "placedAt": "2026-12-09T04:39:50.200611Z"}
 * </pre>
 *
 * Camel's JSON data format is Jackson 2 ({@code com.fasterxml.jackson}); the REST API's is Jackson 3. Jackson 2
 * needs two things said to arrive at the same text: the module for {@code java.time}, and that an
 * {@code Instant} is written as an ISO-8601 string, not as a number of seconds. Records and {@code Money} need
 * nothing. notification-service has the same four lines for reading; the two services share the format, not a
 * class.
 */
final class OrderEventJson {

    private OrderEventJson() {
    }

    static JacksonDataFormat dataFormat() {
        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return new JacksonDataFormat(mapper, OrderPlaced.class);
    }
}
