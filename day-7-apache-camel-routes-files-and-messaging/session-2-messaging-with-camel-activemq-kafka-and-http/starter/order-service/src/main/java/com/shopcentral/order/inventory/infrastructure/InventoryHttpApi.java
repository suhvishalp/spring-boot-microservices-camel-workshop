package com.shopcentral.order.inventory.infrastructure;

import java.util.List;

import com.shopcentral.order.inventory.domain.Inventory;
import com.shopcentral.order.inventory.domain.StockReservation;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.DeleteExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/** inventory-service's API, the part order-service uses, as a declarative client. */
@HttpExchange(url = "/api/inventory", accept = "application/json")
public interface InventoryHttpApi {

    record ReserveRequest(String reference, List<Inventory.Item> lines) {
    }

    @PostExchange(url = "/reservations", contentType = "application/json")
    StockReservation reserve(@RequestBody ReserveRequest request);

    @DeleteExchange("/reservations/{id}")
    void release(@PathVariable String id);

    @DeleteExchange("/reservations")
    void releaseByReference(@RequestParam String reference);
}
