package com.shopcentral.catalog;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code shopcentral.feed.*}: the supplier feed. The Camel routes read the same properties with
 * {@code {{shopcentral.feed.inbox}}} placeholders; this record is for the beans around them.
 *
 * @param inbox            the folder a supplier's feed files are dropped into, relative to the folder the
 *                         service is started in. Files that were handled go to {@code ../done}, files that
 *                         could not be read to {@code ../error}: two folders beside it
 * @param statusPeriod     how often the route {@code feed-inbox-status} looks at the folders
 * @param pollDelay        how long the file route waits between two looks at the inbox
 * @param reviewCategories categories in which a person looks at an item before it enters the catalogue
 *                         (D8-S1): such an item is not imported, it is put into {@code ../review}
 * @param agreements       per supplier, the categories it has agreed to deliver (D8-S1). An item in another
 *                         category is rejected. A supplier that is not listed may deliver everything
 * @param redeliveries     how often a step of the feed's routes that failed is tried again before the message
 *                         goes to the dead-letter route (D8-S2)
 * @param redeliveryDelay  how long to wait before the first new attempt; doubled each time
 */
@ConfigurationProperties("shopcentral.feed")
public record FeedProperties(@DefaultValue("feeds/inbox") String inbox,
                             @DefaultValue("30s") Duration statusPeriod,
                             @DefaultValue("1s") Duration pollDelay,
                             @DefaultValue List<String> reviewCategories,
                             @DefaultValue Map<String, List<String>> agreements,
                             @DefaultValue("2") int redeliveries,
                             @DefaultValue("500ms") Duration redeliveryDelay) {
}
