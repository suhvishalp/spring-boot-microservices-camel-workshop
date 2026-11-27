package com.shopcentral.catalog.product.infrastructure;

import java.time.Instant;

/**
 * When a row was created and last changed: a class of its own in Java, two columns of the owner's table in the
 * database. It has no table and no id.
 */
// TODO(lab-1.1): make this class embeddable
public class AuditStamp {

    // TODO(lab-1.1): the column created_at, required, never updated
    private Instant createdAt;

    // TODO(lab-1.1): the column updated_at, required
    private Instant updatedAt;

    protected AuditStamp() {
    }

    void touch(Instant now) {
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
