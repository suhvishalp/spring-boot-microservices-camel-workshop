package com.shopcentral.order.checkout.application;

import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code shopcentral.checkout.preview.*}: which steps a checkout preview goes through (D8-S2 Lab 2).
 *
 * @param steps      the steps for every store that has no list of its own, in order
 * @param storeSteps a store's own list, by store key
 * @param limitAbove the adaptive preview (Lab 3) checks the daily order limit only for a total above this many
 *                   minor units: small orders are not worth the question
 */
@ConfigurationProperties("shopcentral.checkout.preview")
public record CheckoutPreviewProperties(@DefaultValue({"store", "catalog", "pricing"}) List<String> steps,
                                        @DefaultValue Map<String, List<String>> storeSteps,
                                        @DefaultValue("500000") long limitAbove) {

    public List<String> stepsFor(String storeKey) {
        return storeSteps.getOrDefault(storeKey, steps);
    }
}
