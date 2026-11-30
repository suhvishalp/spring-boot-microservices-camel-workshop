package com.shopcentral.notification.confirmation.infrastructure;

/**
 * What this service reads from the catalogue's answer to {@code GET /api/stores/{key}}: two of its fields. The
 * catalogue's own {@code Store} is not shared; the data format ignores the rest.
 */
public record CatalogueStore(String key, String name) {
}
