package com.shopcentral.notification.confirmation.domain;

/** The way a confirmation reaches the shopper. One adapter today: a log line. */
public interface ConfirmationSender {

    void send(OrderConfirmation confirmation);
}
