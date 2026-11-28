package com.shopcentral.pricing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Pricing as a service of its own: a price per SKU and currency, the discount-rule chain, quotes. */
// TODO(lab-2.2) @EnableDiscoveryClient, and its import
@SpringBootApplication
public class PricingServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(PricingServiceApplication.class, args);
    }
}
