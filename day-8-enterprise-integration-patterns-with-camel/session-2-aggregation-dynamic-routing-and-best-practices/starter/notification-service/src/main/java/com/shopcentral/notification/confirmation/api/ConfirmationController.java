package com.shopcentral.notification.confirmation.api;

import java.net.URI;
import java.time.Instant;
import java.util.List;

import com.shopcentral.notification.confirmation.application.ConfirmationService;
import com.shopcentral.notification.confirmation.domain.OrderConfirmation;
import com.shopcentral.notification.confirmation.domain.OrderPlacedNotice;
import com.shopcentral.shared.domain.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Notifications over HTTP. {@code POST /order-placed} is how order-service told this service about an order
 * until D6-S2, and still the way to try the service by hand; from D7-S2 the news arrives as a message, through
 * a Camel route. The two GETs show what was sent.
 */
@RestController
@RequestMapping("/api/notifications")
public class ConfirmationController {

    /** The body of {@code POST /order-placed}: order-service's {@code OrderPlaced} event as JSON. */
    public record OrderPlacedRequest(@NotBlank String orderNumber, @NotBlank String storeKey,
                                     @NotBlank @Email String email, @NotNull Money total,
                                     @NotNull Instant placedAt) {
    }

    private final ConfirmationService confirmations;

    public ConfirmationController(ConfirmationService confirmations) {
        this.confirmations = confirmations;
    }

    /** 201 when this request sent the confirmation; 200 with the existing one when the order was known. */
    @PostMapping("/order-placed")
    public ResponseEntity<OrderConfirmation> orderPlaced(@Valid @RequestBody OrderPlacedRequest request) {
        ConfirmationService.Outcome outcome = confirmations.orderPlaced(new OrderPlacedNotice(
                request.orderNumber(), request.storeKey(), request.email(), request.total(), request.placedAt()));
        OrderConfirmation confirmation = outcome.confirmation();
        return outcome.sent()
                ? ResponseEntity.created(URI.create("/api/notifications/confirmations/"
                        + confirmation.orderNumber())).body(confirmation)
                : ResponseEntity.ok(confirmation);
    }

    /** The newest confirmations, for one e-mail address with {@code ?email=}. */
    @GetMapping("/confirmations")
    public List<OrderConfirmation> latest(@RequestParam(required = false) String email) {
        return confirmations.latest(email);
    }

    @GetMapping("/confirmations/{orderNumber}")
    public OrderConfirmation get(@PathVariable String orderNumber) {
        return confirmations.get(orderNumber);
    }
}
