package com.shopcentral.order.testing;

import java.util.UUID;

import com.shopcentral.testing.Http;
import tools.jackson.databind.JsonNode;

/** What the fault-tolerance tests of D5-S1 all need: an order of a new shopper, and that shopper's audit trail. */
public final class Checkouts {

    private Checkouts() {
    }

    public static String newEmail() {
        return "resilience-" + UUID.randomUUID() + "@example.com";
    }

    /** The standard order of the course (three kurtas and a speaker) for this e-mail address. */
    public static String order(String email) {
        return """
                {"storeKey": "in", "email": "%s",
                 "lines": [{"sku": "KURTA-M", "quantity": 3}, {"sku": "SPEAKER-BLK", "quantity": 1}]}"""
                .formatted(email);
    }

    /** The outcomes in the audit trail for this e-mail address, newest first. */
    public static java.util.List<String> outcomes(Http http, String email) {
        java.util.List<String> outcomes = new java.util.ArrayList<>();
        for (JsonNode attempt : http.get("/api/order-attempts").body()) {
            if (attempt.get("email").asString().equals(email)) {
                outcomes.add(attempt.get("outcome").asString());
            }
        }
        return outcomes;
    }
}
