package com.shopcentral.catalog.feed.infrastructure;

import com.shopcentral.catalog.FeedProperties;
import com.shopcentral.catalog.feed.domain.SupplierFeedItem;
import org.springframework.stereotype.Component;

/**
 * The deciders of the feed's content-based router that are too much for one line of Simple (D8-S1 Lab 2). A
 * Spring bean; the route asks it with {@code .when(method(rules, "outsideAgreement"))}, and a method that
 * returns a {@code boolean} is a predicate. Camel fills the parameters: the body by its type, a header by the
 * annotation.
 *
 * <p>These are rules about the <em>delivery</em> (who may send what), and they need configuration. Whether an
 * item is fit for the catalogue is not decided here: that is the importer's rule, as before.
 */
@Component
public class FeedItemRules {

    private final FeedProperties properties;

    public FeedItemRules(FeedProperties properties) {
        this.properties = properties;
    }

    /**
     * Whether this supplier sends an item in a category it has not agreed to deliver. A supplier without an
     * agreement in {@code shopcentral.feed.agreements} may deliver everything.
     */
    // TODO(lab-2.2): bind the first parameter to the message header "supplier" with @Header, and write the
    //                rule: no agreement on record means false; otherwise true when the item's category is
    //                missing or is not among the agreed ones.
    public boolean outsideAgreement(String supplier, SupplierFeedItem item) {
        return false;
    }
}
