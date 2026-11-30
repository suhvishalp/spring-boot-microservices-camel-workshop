package com.shopcentral.notification.confirmation.infrastructure;

import com.shopcentral.notification.confirmation.domain.ConfirmationSender;
import com.shopcentral.notification.confirmation.domain.OrderConfirmation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** "Sends" a confirmation by writing one log line. There is no mail server in this course. */
@Component
public class LoggingConfirmationSender implements ConfirmationSender {

    private static final Logger log = LoggerFactory.getLogger("order-confirmations");

    @Override
    public void send(OrderConfirmation confirmation) {
        log.info("Confirmation of {} sent to {}: {} {} to pay{}", confirmation.orderNumber(), confirmation.email(),
                confirmation.total().centAmount(), confirmation.total().currencyCode(),
                confirmation.storeName() == null ? "" : " (" + confirmation.storeName() + ")");
    }
}
