package com.shopcentral.order.catalog.domain;

/** The way to the catalogue's stores. The use cases know this interface, not how the answer travels. */
public interface StoreLookup {

    /** @throws com.shopcentral.shared.domain.NotFoundException when there is no such store */
    StoreInfo find(String storeKey);
}
