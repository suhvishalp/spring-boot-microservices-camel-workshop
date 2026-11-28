-- pricing-service's own tables, in its own database. A price belongs to a SKU, and the SKU is all pricing
-- knows of the catalogue: there is no foreign key to catalog.variants, and there cannot be one. The two
-- tables are in different databases, owned by different services.

CREATE TABLE prices (
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    sku           VARCHAR(64) NOT NULL,
    currency_code VARCHAR(3)  NOT NULL,
    cent_amount   BIGINT      NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_prices_sku_currency UNIQUE (sku, currency_code)
);
