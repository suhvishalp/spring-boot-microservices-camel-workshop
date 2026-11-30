package com.shopcentral.notification.confirmation.infrastructure;

import java.util.Locale;

import com.shopcentral.notification.confirmation.domain.OrderPlacedNotice;
import org.springframework.stereotype.Component;

/**
 * The transformation after unmarshalling (D7-S2 Lab 2). Unmarshalling fills a bean with whatever the message
 * said; it does not ask whether that is usable. Over HTTP the controller's {@code @Valid} asks; a message has no
 * controller, so the route calls this bean: a notice without an order number, an address or an amount is
 * refused with an exception, and the address is tidied (trimmed, lower case) before anything is stored.
 */
@Component
public class OrderPlacedNoticeCheck {

    public OrderPlacedNotice checked(OrderPlacedNotice notice) {
        if (notice == null || isBlank(notice.orderNumber()) || isBlank(notice.storeKey())
                || isBlank(notice.email()) || !notice.email().contains("@") || notice.total() == null
                || notice.placedAt() == null) {
            throw new IllegalArgumentException("Not a usable order-placed message: orderNumber, storeKey, an "
                    + "e-mail address, total and placedAt are required");
        }
        // TODO(lab-2.3): the transformation: the notice with its address trimmed and in lower case.
        return notice;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
