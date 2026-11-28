-- order-service's own tables, in its own database. A SKU or a store key in these tables is a value, copied
-- from another service's answer; there is no foreign key out of this database, and there cannot be one.

CREATE TABLE carts (
    id         VARCHAR(36) NOT NULL,
    store_key  VARCHAR(32) NOT NULL,
    status     VARCHAR(16) NOT NULL,
    -- Optimistic locking: counted up by every update, and part of every update's WHERE clause.
    version    BIGINT      NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id)
);

CREATE TABLE cart_lines (
    cart_id  VARCHAR(36) NOT NULL,
    sku      VARCHAR(64) NOT NULL,
    quantity INT         NOT NULL,
    PRIMARY KEY (cart_id, sku),
    CONSTRAINT fk_cart_lines_cart FOREIGN KEY (cart_id) REFERENCES carts (id)
);

CREATE TABLE orders (
    id             BIGINT       NOT NULL AUTO_INCREMENT,
    order_number   VARCHAR(16)  NOT NULL,
    store_key      VARCHAR(32)  NOT NULL,
    email          VARCHAR(254) NOT NULL,
    currency_code  VARCHAR(3)   NOT NULL,
    subtotal       BIGINT       NOT NULL,
    discount_total BIGINT       NOT NULL,
    total          BIGINT       NOT NULL,
    status         VARCHAR(16)  NOT NULL,
    placed_at      DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_orders_number UNIQUE (order_number)
);

CREATE INDEX ix_orders_email_placed ON orders (email, placed_at);

CREATE TABLE order_lines (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    order_id   BIGINT       NOT NULL,
    sku        VARCHAR(64)  NOT NULL,
    name       VARCHAR(250) NOT NULL,
    quantity   INT          NOT NULL,
    unit_price BIGINT       NOT NULL,
    line_total BIGINT       NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_order_lines_order FOREIGN KEY (order_id) REFERENCES orders (id)
);

-- One row: the last order number handed out. The first order is SC-1001.
CREATE TABLE order_numbers (
    id          INT    NOT NULL,
    last_number BIGINT NOT NULL,
    PRIMARY KEY (id)
);

INSERT INTO order_numbers (id, last_number) VALUES (1, 1000);

-- The audit trail of order attempts, written in transactions of its own.
CREATE TABLE order_attempts (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    email      VARCHAR(254) NOT NULL,
    outcome    VARCHAR(16)  NOT NULL,
    detail     VARCHAR(250) NULL,
    created_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id)
);
