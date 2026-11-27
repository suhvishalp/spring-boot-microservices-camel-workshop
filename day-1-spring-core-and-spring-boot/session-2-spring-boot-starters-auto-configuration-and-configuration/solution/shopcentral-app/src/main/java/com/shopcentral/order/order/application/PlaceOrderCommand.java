package com.shopcentral.order.order.application;

import java.util.List;

/** What a shopper sends to place an order. */
public record PlaceOrderCommand(String storeKey, String email, List<Line> lines) {

    public record Line(String sku, int quantity) {
    }
}
