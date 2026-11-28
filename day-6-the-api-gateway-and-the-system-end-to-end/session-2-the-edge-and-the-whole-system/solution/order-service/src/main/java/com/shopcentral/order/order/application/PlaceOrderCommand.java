package com.shopcentral.order.order.application;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

/** What a shopper sends to place an order. */
public record PlaceOrderCommand(
        @NotBlank String storeKey,
        @NotBlank @Email String email,
        @NotEmpty List<@Valid Line> lines) {

    public record Line(@NotBlank String sku, @Min(1) int quantity) {
    }
}
