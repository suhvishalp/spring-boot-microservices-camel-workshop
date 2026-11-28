package com.shopcentral.order.order.infrastructure;

import com.shopcentral.order.order.domain.OrderPlaced;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/** notification-service's API, the one route order-service uses, as a declarative client. */
@HttpExchange(url = "/api/notifications", accept = "application/json")
public interface NotificationHttpApi {

    /** The event as JSON is the whole request: the record is the message. */
    @PostExchange(url = "/order-placed", contentType = "application/json")
    void orderPlaced(@RequestBody OrderPlaced event);
}
