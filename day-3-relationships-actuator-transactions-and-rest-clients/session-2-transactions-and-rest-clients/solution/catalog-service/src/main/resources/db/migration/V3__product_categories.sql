-- A product can be listed in several categories, and a category lists many products: many-to-many.
-- Neither table can carry the other's key, so the pairs get a table of their own, the join table.
-- products.category_key stays: it is the product's main category.

CREATE TABLE product_categories (
    product_id  BIGINT NOT NULL,
    category_id BIGINT NOT NULL,
    -- The pair is the key: a product is in a category once.
    PRIMARY KEY (product_id, category_id),
    CONSTRAINT fk_product_categories_product  FOREIGN KEY (product_id)  REFERENCES products (id),
    CONSTRAINT fk_product_categories_category FOREIGN KEY (category_id) REFERENCES categories (id)
);

-- Every product that exists is listed in its main category.
INSERT INTO product_categories (product_id, category_id)
SELECT p.id, c.id FROM products p JOIN categories c ON c.category_key = p.category_key;

-- And two of them in a second one.
INSERT INTO product_categories (product_id, category_id) VALUES
    ((SELECT id FROM products WHERE product_key = 'silk-scarf'),   (SELECT id FROM categories WHERE category_key = 'men')),
    ((SELECT id FROM products WHERE product_key = 'denim-jacket'), (SELECT id FROM categories WHERE category_key = 'women'));
