package com.shopcentral.order.order.domain;

import com.shopcentral.shared.domain.Money;

public record OrderLine(String sku, String name, int quantity, Money unitPrice, Money lineTotal) {
}
