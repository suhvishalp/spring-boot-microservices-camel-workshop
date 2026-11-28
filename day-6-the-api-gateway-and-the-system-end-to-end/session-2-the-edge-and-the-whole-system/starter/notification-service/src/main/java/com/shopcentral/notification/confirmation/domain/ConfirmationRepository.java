package com.shopcentral.notification.confirmation.domain;

import java.util.List;
import java.util.Optional;

public interface ConfirmationRepository {

    Optional<OrderConfirmation> findByOrderNumber(String orderNumber);

    /** Newest first; for one e-mail address when {@code email} is not {@code null}. */
    List<OrderConfirmation> latest(String email, int limit);

    /** @return {@code false} when a confirmation for that order number was already there, and nothing was stored */
    boolean saveIfNew(OrderConfirmation confirmation);
}
