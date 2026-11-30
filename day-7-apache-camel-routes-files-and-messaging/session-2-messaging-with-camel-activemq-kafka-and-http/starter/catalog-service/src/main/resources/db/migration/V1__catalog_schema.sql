-- The catalogue's tables. Flyway runs this once per database and records it in flyway_schema_history;
-- a file that has run is never edited again. The next change is V3.

CREATE TABLE stores (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    store_key     VARCHAR(32)  NOT NULL,
    name          VARCHAR(120) NOT NULL,
    country_code  VARCHAR(2)   NOT NULL,
    currency_code VARCHAR(3)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_stores_key UNIQUE (store_key)
);

CREATE TABLE categories (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    category_key VARCHAR(64)  NOT NULL,
    name         VARCHAR(120) NOT NULL,
    parent_key   VARCHAR(64)  NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_categories_key UNIQUE (category_key),
    CONSTRAINT fk_categories_parent FOREIGN KEY (parent_key) REFERENCES categories (category_key)
);

CREATE TABLE products (
    id           BIGINT        NOT NULL AUTO_INCREMENT,
    product_key  VARCHAR(64)   NOT NULL,
    name         VARCHAR(120)  NOT NULL,
    description  VARCHAR(2000) NULL,
    brand        VARCHAR(80)   NOT NULL,
    category_key VARCHAR(64)   NOT NULL,
    status       VARCHAR(16)   NOT NULL,
    created_at   DATETIME(6)   NOT NULL,
    updated_at   DATETIME(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_products_key UNIQUE (product_key),
    CONSTRAINT fk_products_category FOREIGN KEY (category_key) REFERENCES categories (category_key)
);

CREATE INDEX ix_products_status ON products (status);

CREATE TABLE variants (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    product_id BIGINT       NOT NULL,
    sku        VARCHAR(64)  NOT NULL,
    name       VARCHAR(120) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_variants_sku UNIQUE (sku),
    CONSTRAINT fk_variants_product FOREIGN KEY (product_id) REFERENCES products (id)
);
