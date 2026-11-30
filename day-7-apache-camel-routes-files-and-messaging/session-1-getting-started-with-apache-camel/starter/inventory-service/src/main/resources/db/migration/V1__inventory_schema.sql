-- inventory-service's own tables, in its own database. The SKU is the same text the catalogue uses, and that
-- is the whole connection: no foreign key leaves this database, and no other service reads these tables.
-- Whoever wants to know the stock asks GET /api/inventory/stock/{sku}.

CREATE TABLE stock (
    sku      VARCHAR(64) NOT NULL,
    on_hand  INT         NOT NULL,
    reserved INT         NOT NULL DEFAULT 0,
    version  BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (sku),
    CONSTRAINT ck_stock_not_oversold CHECK (reserved >= 0 AND reserved <= on_hand)
);

CREATE TABLE reservations (
    id         VARCHAR(36) NOT NULL,
    reference  VARCHAR(64) NOT NULL,
    status     VARCHAR(16) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_reservations_reference UNIQUE (reference)
);

CREATE TABLE reservation_lines (
    reservation_id VARCHAR(36) NOT NULL,
    sku            VARCHAR(64) NOT NULL,
    quantity       INT         NOT NULL,
    PRIMARY KEY (reservation_id, sku),
    CONSTRAINT fk_reservation_lines_reservation FOREIGN KEY (reservation_id) REFERENCES reservations (id)
);
