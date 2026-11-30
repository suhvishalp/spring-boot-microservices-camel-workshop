package com.shopcentral.catalog.feed.infrastructure;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.catalog.feed.domain.SupplierFeed;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import org.springframework.stereotype.Component;

/**
 * The transformation after unmarshalling (D7-S1 Lab 4): a supplier's own format, already Java beans, becomes
 * the importer's model. A Spring bean without a Camel type; the route calls it with {@code .bean(...)}.
 *
 * <p>It translates and decides nothing. A product without a category or a variant without a SKU is passed on
 * as it is: whether an item can be used is the importer's rule, and it reports what it rejects.
 */
@Component
public class FeedTranslator {

    /** Products with their variants inside become one line per variant. */
    public SupplierFeed fromHarbourline(HarbourlineCatalogue catalogue) {
        List<SupplierFeedItem> items = new ArrayList<>();
        for (HarbourlineCatalogue.Product product : orEmpty(catalogue.products())) {
            for (HarbourlineCatalogue.Variant variant : orEmpty(product.variants())) {
                items.add(new SupplierFeedItem(product.code(), product.title(), product.brand(),
                        product.category(), variant.sku(), variant.label()));
            }
        }
        return new SupplierFeed(catalogue.supplier(), items);
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
