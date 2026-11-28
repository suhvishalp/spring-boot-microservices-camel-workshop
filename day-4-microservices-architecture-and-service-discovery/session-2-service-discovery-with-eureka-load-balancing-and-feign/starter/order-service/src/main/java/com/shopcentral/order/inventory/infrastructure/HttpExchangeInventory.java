package com.shopcentral.order.inventory.infrastructure;

import java.util.List;

import com.shopcentral.order.inventory.domain.Inventory;
import com.shopcentral.order.inventory.domain.StockReservation;
import com.shopcentral.order.shared.infrastructure.ClientProperties;
import com.shopcentral.order.shared.infrastructure.UpstreamErrors;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/** The {@link Inventory} port, answered by inventory-service. */
@Component
public class HttpExchangeInventory implements Inventory {

    static final String SERVICE = "inventory-service";

    private final InventoryHttpApi inventory;

    public HttpExchangeInventory(RestClient.Builder builder, ClientProperties clients) {
        RestClient restClient = builder
                .baseUrl(clients.inventory().baseUrl())
                .requestFactory(clients.requestFactory())
                .defaultStatusHandler(HttpStatusCode::isError, (request, response) -> {
                    throw UpstreamErrors.ofResponse(SERVICE, response);
                })
                .build();
        this.inventory = HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
                .createClient(InventoryHttpApi.class);
    }

    @Override
    public StockReservation reserve(String reference, List<Item> items) {
        try {
            return inventory.reserve(new InventoryHttpApi.ReserveRequest(reference, items));
        } catch (ResourceAccessException e) {
            throw UpstreamErrors.ofFailure(SERVICE, e);
        }
    }

    @Override
    public void release(String reservationId) {
        try {
            inventory.release(reservationId);
        } catch (ResourceAccessException e) {
            throw UpstreamErrors.ofFailure(SERVICE, e);
        }
    }
}
