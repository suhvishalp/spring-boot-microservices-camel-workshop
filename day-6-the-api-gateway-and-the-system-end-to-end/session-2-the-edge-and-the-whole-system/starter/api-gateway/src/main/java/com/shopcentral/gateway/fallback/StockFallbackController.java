package com.shopcentral.gateway.fallback;

import java.util.LinkedHashMap;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * D6-S2 Lab 3 · The fallback of the route {@code stock}. {@code GET /api/stock/{sku}} is what a product page
 * asks to show "in stock" or "2 left". When inventory-service fails, is too slow, or the route's circuit
 * breaker is open, the gateway forwards the request here instead (the route says
 * {@code fallbackUri: forward:/fallback/stock}), and the page gets an answer it can use:
 *
 * <pre>
 * 200  {"sku": "KURTA-M", "available": null, "known": false}        X-Fallback: stock
 * </pre>
 *
 * "We do not know right now" in the place of an error: the page shows the product without the stock badge.
 * That is a decision about one read. The same fallback on a checkout would be wrong, and the checkout has its
 * own answer to a missing inventory-service (D5-S1).
 *
 * <p>The path is not routed from outside as such ({@code /fallback/**} is not under {@code /api}); it is still
 * an ordinary controller, reachable on the gateway's port.
 */
@RestController
public class StockFallbackController {

    private static final Logger log = LoggerFactory.getLogger(StockFallbackController.class);

    @RequestMapping("/fallback/stock")
    public ResponseEntity<Map<String, Object>> stockIsNotKnown(HttpServletRequest request) {
        // TODO(lab-3.3): the path that was asked for (a forward keeps it in the request attribute
        //  "jakarta.servlet.forward.request_uri"), the SKU at its end, one warning in the log, and the answer
        //  200 {"sku": ..., "available": null, "known": false} with the header X-Fallback: stock.
        return ResponseEntity.noContent().build();
    }
}
