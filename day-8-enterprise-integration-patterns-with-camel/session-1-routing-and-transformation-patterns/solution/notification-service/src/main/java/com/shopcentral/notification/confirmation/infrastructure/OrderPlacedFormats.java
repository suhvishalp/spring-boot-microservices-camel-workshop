package com.shopcentral.notification.confirmation.infrastructure;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.shopcentral.notification.confirmation.domain.OrderPlacedNotice;
import org.apache.camel.component.jackson.JacksonDataFormat;
import org.apache.camel.component.jacksonxml.JacksonXMLDataFormat;

/**
 * How an order-placed message is read, decided once for both sides: the JSON on the queue or topic is exactly
 * the JSON of the REST API, and order-service writes it with the same settings.
 *
 * <pre>
 * {"orderNumber": "SC-1028", "storeKey": "in", "email": "asha@example.com",
 *  "total": {"currencyCode": "INR", "centAmount": 789412}, "placedAt": "2026-12-09T04:39:50.200611Z"}
 * </pre>
 *
 * Camel's data formats are Jackson 2 ({@code com.fasterxml.jackson}); the REST API is Jackson 3. Jackson 2
 * needs the module for {@code java.time} to read the instant. And this side is a tolerant reader: a field it
 * does not know is ignored, so that order-service can add one without breaking this service.
 *
 * <p>The XML form is the same message with elements for properties ({@code messages/order-placed.xml}); the
 * same record is filled, by Jackson's XML module.
 */
final class OrderPlacedFormats {

    private OrderPlacedFormats() {
    }

    static JacksonDataFormat json() {
        return json(OrderPlacedNotice.class);
    }

    static JacksonDataFormat json(Class<?> type) {
        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        return new JacksonDataFormat(mapper, type);
    }

    static JacksonXMLDataFormat xml() {
        XmlMapper mapper = new XmlMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        return new JacksonXMLDataFormat(mapper, OrderPlacedNotice.class);
    }
}
