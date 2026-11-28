package com.shopcentral.order.inventory.domain;

/** A reservation as order-service sees it: the id to release it by. */
public record StockReservation(String id, String reference, String status) {
}
