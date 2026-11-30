package com.shopcentral.order.checkout.api;

import java.util.List;

import com.shopcentral.order.checkout.domain.CheckoutPreview;
import com.shopcentral.order.checkout.domain.CheckoutPreviewer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What a checkout would cost and whether it would be taken (D8-S2). Nothing is reserved and nothing is stored;
 * the answer is always 200 with a preview, and {@code orderable} and {@code notes} say how it stands. The
 * answer's {@code steps} are the way the request took: compare the two routes for the same body.
 */
@RestController
@RequestMapping("/api/checkout")
public class CheckoutPreviewController {

    /** The body of both requests: an order as for {@code POST /api/orders}, the address optional. */
    public record PreviewRequest(@NotBlank String storeKey, @Email String email,
                                 @NotEmpty List<@Valid Line> lines) {

        public record Line(@NotBlank String sku, @Min(1) int quantity) {
        }

        List<CheckoutPreview.Item> items() {
            return lines.stream().map(line -> new CheckoutPreview.Item(line.sku(), line.quantity())).toList();
        }
    }

    private final CheckoutPreviewer previewer;

    public CheckoutPreviewController(CheckoutPreviewer previewer) {
        this.previewer = previewer;
    }

    /** Lab 2, the routing slip: every step of the store's list, in the list's order. */
    @PostMapping("/preview")
    public CheckoutPreview preview(@Valid @RequestBody PreviewRequest request) {
        return previewer.preview(request.storeKey(), request.email(), request.items());
    }

    /** Lab 3, the dynamic router: as many steps as it takes to know the answer. */
    @PostMapping("/preview/adaptive")
    public CheckoutPreview adaptivePreview(@Valid @RequestBody PreviewRequest request) {
        return previewer.adaptivePreview(request.storeKey(), request.email(), request.items());
    }
}
