package com.shopcentral.order.order.domain;

public enum OrderStatus {
    PLACED,
    /**
     * Taken while inventory-service could not be asked (D5-S1): the order exists, its stock is not reserved
     * yet. What the shopper is told: "we have your order and will confirm it".
     */
    AWAITING_STOCK,
    CANCELLED
}
