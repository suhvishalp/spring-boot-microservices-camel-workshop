package com.shopcentral.catalog;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code shopcentral.feed.*}: the supplier feed's folder. The Camel routes read the same properties with
 * {@code {{shopcentral.feed.inbox}}} placeholders; this record is for the beans around them.
 *
 * @param inbox        the folder a supplier's feed files are dropped into, relative to the folder the service
 *                     is started in. Files that were imported go to {@code ../done}, files that could not be
 *                     read to {@code ../error}: two folders beside it
 * @param statusPeriod how often the route {@code feed-inbox-status} looks at the folders
 * @param pollDelay    how long the file routes wait between two looks at the inbox
 */
@ConfigurationProperties("shopcentral.feed")
public record FeedProperties(@DefaultValue("feeds/inbox") String inbox,
                             @DefaultValue("30s") Duration statusPeriod,
                             @DefaultValue("1s") Duration pollDelay) {
}
