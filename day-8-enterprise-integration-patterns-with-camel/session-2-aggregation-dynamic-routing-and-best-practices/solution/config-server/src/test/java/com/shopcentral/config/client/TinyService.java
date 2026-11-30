package com.shopcentral.config.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.context.annotation.Bean;

/**
 * A service made of nothing but a name and the config client: what {@code ConfigClientTest} and
 * {@code RefreshFromGitTest} start to read from the server the way pricing-service or order-service does. It
 * reads {@code client.yml} (the block every service has in its {@code application.yml}), not this module's
 * {@code application.yml}, which is the server's.
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@EnableConfigurationProperties(TinyService.Checkout.class)
public class TinyService {

    /** Built once, from the value of that moment: a refresh does not reach it. */
    public record BuiltOnce(int bulkPercent) {
    }

    /** In the refresh scope: thrown away by a refresh and built again when it is next used. */
    public static class Refreshed {

        private final int bulkPercent;

        Refreshed(int bulkPercent) {
            this.bulkPercent = bulkPercent;
        }

        public int bulkPercent() {
            return bulkPercent;
        }
    }

    /** A properties class with setters, like order-service's CheckoutProperties: bound again by a refresh. */
    @ConfigurationProperties("shopcentral.checkout")
    public static class Checkout {

        private String whenInventoryIsUnavailable;

        public String getWhenInventoryIsUnavailable() {
            return whenInventoryIsUnavailable;
        }

        public void setWhenInventoryIsUnavailable(String whenInventoryIsUnavailable) {
            this.whenInventoryIsUnavailable = whenInventoryIsUnavailable;
        }
    }

    @Bean
    BuiltOnce builtOnce(@Value("${shopcentral.pricing.bulk.percent:0}") int bulkPercent) {
        return new BuiltOnce(bulkPercent);
    }

    @Bean
    @RefreshScope
    Refreshed refreshed(@Value("${shopcentral.pricing.bulk.percent:0}") int bulkPercent) {
        return new Refreshed(bulkPercent);
    }
}
