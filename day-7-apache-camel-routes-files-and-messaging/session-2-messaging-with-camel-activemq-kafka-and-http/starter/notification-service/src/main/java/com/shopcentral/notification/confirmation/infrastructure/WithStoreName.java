package com.shopcentral.notification.confirmation.infrastructure;

import com.shopcentral.notification.confirmation.domain.OrderPlacedNotice;
import org.apache.camel.AggregationStrategy;
import org.apache.camel.Exchange;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Puts the two messages of an {@code enrich} together (D7-S2 Lab 5): the notice that is travelling along the
 * route, and the catalogue's answer about its store. The result is the notice with the store's name.
 *
 * <p>The catalogue is another service: it can be down, slow, or not know the store. None of that is a reason
 * not to confirm an order, so a failed call leaves the notice as it was and costs a warning.
 */
public class WithStoreName implements AggregationStrategy {

    private static final Logger log = LoggerFactory.getLogger(WithStoreName.class);

    @Override
    public Exchange aggregate(Exchange original, Exchange answer) {
        // TODO(lab-5.2): the notice of "original", the CatalogueStore of "answer" (none when the call failed).
        //  With a name: the notice with the store's name as the new body. Without: a warning, and the notice
        //  as it was.
        return original;
    }

    private static String reason(Exchange answer) {
        if (answer == null || answer.getException() == null) {
            return "no name in its answer";
        }
        String message = answer.getException().getMessage();
        return message == null ? answer.getException().getClass().getSimpleName()
                : message.lines().findFirst().orElse("");
    }
}
