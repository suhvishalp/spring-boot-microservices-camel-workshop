package com.shopcentral.catalog;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code shopcentral.feed.*}
 *
 * @param file a supplier feed to import at start-up; empty for none
 */
@ConfigurationProperties("shopcentral.feed")
public record FeedProperties(@DefaultValue("") String file) {
}
