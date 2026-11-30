package com.shopcentral.order.order.domain;

import java.util.List;

/** The events published so far, oldest first. */
public interface OrderEventLog {

    List<OrderPlaced> published();
}
