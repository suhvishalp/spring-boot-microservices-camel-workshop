-- notification-service's own table, in its own database. An order number here is a value that arrived in a
-- message; there is no foreign key to the orders database, and there cannot be one.

CREATE TABLE order_confirmations (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    -- One confirmation per order: the unique key is what makes a repeated notice harmless.
    order_number  VARCHAR(16)  NOT NULL,
    store_key     VARCHAR(32)  NOT NULL,
    email         VARCHAR(254) NOT NULL,
    currency_code VARCHAR(3)   NOT NULL,
    total         BIGINT       NOT NULL,
    placed_at     DATETIME(6)  NOT NULL,
    sent_at       DATETIME(6)  NOT NULL,
    -- The request id the notice arrived under: the thread from this row back to the shopper's request.
    request_id    VARCHAR(64)  NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_order_confirmations_order UNIQUE (order_number)
);

CREATE INDEX ix_order_confirmations_email ON order_confirmations (email);
CREATE INDEX ix_order_confirmations_request ON order_confirmations (request_id);
