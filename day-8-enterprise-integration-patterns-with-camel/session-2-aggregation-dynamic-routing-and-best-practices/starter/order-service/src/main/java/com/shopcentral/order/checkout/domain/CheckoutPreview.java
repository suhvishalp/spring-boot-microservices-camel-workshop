package com.shopcentral.order.checkout.domain;

import java.util.ArrayList;
import java.util.List;

import com.shopcentral.shared.domain.Money;

/**
 * What a checkout would do, without doing it: nothing is reserved and nothing is stored. It is also the message
 * that travels through the preview routes (D8-S2 Labs 2 and 3): each step reads it and answers with a new one.
 *
 * @param email     the shopper's address, or {@code null} when the preview is asked without one
 * @param orderable whether an order of these lines would be taken, as far as the steps that ran can tell
 * @param steps     the steps the preview went through, in order: the itinerary it actually had
 * @param notes     what the steps found worth saying; when not orderable, why
 */
public record CheckoutPreview(String storeKey, String email, List<Item> items, String currencyCode,
                              List<Line> lines, Money total, boolean orderable, List<String> steps,
                              List<String> notes) {

    /** What the shopper asked for. */
    public record Item(String sku, int quantity) {
    }

    /** A line as the order would have it. */
    public record Line(String sku, int quantity, Money unitPrice, Money lineTotal) {
    }

    public static CheckoutPreview of(String storeKey, String email, List<Item> items) {
        return new CheckoutPreview(storeKey, email, List.copyOf(items), null, List.of(), null, true, List.of(),
                List.of());
    }

    /** This preview after one more step. */
    public CheckoutPreview after(String step) {
        return new CheckoutPreview(storeKey, email, items, currencyCode, lines, total, orderable,
                plus(steps, step), notes);
    }

    public CheckoutPreview withCurrency(String currencyCode) {
        return new CheckoutPreview(storeKey, email, items, currencyCode, lines, total, orderable, steps, notes);
    }

    public CheckoutPreview withLines(List<Line> lines, Money total) {
        return new CheckoutPreview(storeKey, email, items, currencyCode, List.copyOf(lines), total, orderable,
                steps, notes);
    }

    public CheckoutPreview withNote(String note) {
        return new CheckoutPreview(storeKey, email, items, currencyCode, lines, total, orderable, steps,
                plus(notes, note));
    }

    /** An order of these lines would not be taken, and why. */
    public CheckoutPreview refused(String why) {
        return new CheckoutPreview(storeKey, email, items, currencyCode, lines, total, false, steps,
                plus(notes, why));
    }

    public boolean went(String step) {
        return steps.contains(step);
    }

    private static List<String> plus(List<String> list, String one) {
        List<String> all = new ArrayList<>(list);
        all.add(one);
        return List.copyOf(all);
    }
}
