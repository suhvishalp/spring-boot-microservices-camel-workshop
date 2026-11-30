package com.shopcentral.notification.confirmation.application;

import java.time.Clock;
import java.util.List;

import com.shopcentral.notification.confirmation.domain.ConfirmationRepository;
import com.shopcentral.notification.confirmation.domain.ConfirmationSender;
import com.shopcentral.notification.confirmation.domain.OrderConfirmation;
import com.shopcentral.notification.confirmation.domain.OrderPlacedNotice;
import com.shopcentral.shared.domain.NotFoundException;
import com.shopcentral.starter.RequestIdFilter;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The use case of this service, and <strong>the seam for Day 7</strong>: {@link #orderPlaced} is what happens
 * when an order was placed, whoever brings the news. {@code ConfirmationController} calls it for an HTTP
 * request; from D7-S2 the Camel route {@code order-placed-notice}, which gets the same message from a queue or
 * a topic, calls the same method.
 */
@Service
public class ConfirmationService {

    /** What {@link #orderPlaced} did: the confirmation, and whether this call sent it. */
    public record Outcome(OrderConfirmation confirmation, boolean sent) {
    }

    private final ConfirmationRepository confirmations;
    private final ConfirmationSender sender;
    private final Clock clock;

    public ConfirmationService(ConfirmationRepository confirmations, ConfirmationSender sender, Clock clock) {
        this.confirmations = confirmations;
        this.sender = sender;
        this.clock = clock;
    }

    /**
     * Sends one confirmation per order, however often the news arrives. The order number is the key: a second
     * notice for the same order answers with the confirmation that is there and sends nothing. Over HTTP that
     * makes the request safe to repeat; with a queue, where a message can be delivered twice, it is what keeps
     * a shopper from getting two e-mails.
     */
    @Transactional
    public Outcome orderPlaced(OrderPlacedNotice notice) {
        OrderConfirmation confirmation = new OrderConfirmation(notice.orderNumber(), notice.storeKey(),
                notice.email(), notice.total(), notice.placedAt(), clock.instant(),
                // The request id is in the logging context of the thread that handles the request. A Camel
                // route runs on a thread of its own: there the route puts it into that context, from a header
                // of the message (MessageRequestId).
                MDC.get(RequestIdFilter.MDC_KEY), notice.storeName());
        if (!confirmations.saveIfNew(confirmation)) {
            return new Outcome(get(notice.orderNumber()), false);
        }
        sender.send(confirmation);
        return new Outcome(confirmation, true);
    }

    @Transactional(readOnly = true)
    public OrderConfirmation get(String orderNumber) {
        return confirmations.findByOrderNumber(orderNumber)
                .orElseThrow(() -> new NotFoundException("Confirmation for order", orderNumber));
    }

    @Transactional(readOnly = true)
    public List<OrderConfirmation> latest(String email) {
        return confirmations.latest(email, 50);
    }
}
