-- The catalogue's seed: two stores, eight categories, ten products, twenty variants.

INSERT INTO stores (store_key, name, country_code, currency_code) VALUES
    ('in', 'ShopCentral India', 'IN', 'INR'),
    ('uk', 'ShopCentral United Kingdom', 'GB', 'GBP');

-- Parents before children: the foreign key is checked row by row.
INSERT INTO categories (category_key, name, parent_key) VALUES
    ('fashion', 'Fashion', NULL),
    ('women', 'Women', 'fashion'),
    ('men', 'Men', 'fashion'),
    ('electronics', 'Electronics', NULL),
    ('audio', 'Audio', 'electronics'),
    ('home', 'Home', NULL),
    ('kitchen', 'Kitchen', 'home'),
    ('books', 'Books', NULL);

INSERT INTO products (product_key, name, description, brand, category_key, status, created_at, updated_at) VALUES
    ('cotton-kurta', 'Cotton Kurta',
     'A hand-block-printed cotton kurta with a mandarin collar and side slits.',
     'Aarna', 'women', 'PUBLISHED', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)),
    ('silk-scarf', 'Silk Scarf',
     'A square scarf in printed mulberry silk, hand-rolled at the edges.',
     'Aarna', 'women', 'PUBLISHED', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)),
    ('linen-shirt', 'Linen Shirt',
     'A relaxed shirt in washed linen with a button-down collar.',
     'Northfield', 'men', 'PUBLISHED', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)),
    ('denim-jacket', 'Denim Jacket',
     'A classic trucker jacket in mid-wash denim.',
     'Northfield', 'men', 'PUBLISHED', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)),
    ('rain-jacket', 'Rain Jacket',
     'A packable waterproof jacket. Not on sale yet.',
     'Northfield', 'men', 'DRAFT', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)),
    ('boom-speaker', 'Boom Speaker',
     'A portable Bluetooth speaker with twelve hours of battery.',
     'Sonic', 'audio', 'PUBLISHED', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)),
    ('studio-headphones', 'Studio Headphones',
     'Closed-back headphones with a detachable cable.',
     'Sonic', 'audio', 'PUBLISHED', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)),
    ('cast-iron-pan', 'Cast Iron Pan',
     'A pre-seasoned cast iron frying pan that goes from hob to oven.',
     'Hearth', 'kitchen', 'PUBLISHED', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)),
    ('chef-knife', 'Chef''s Knife',
     'A 20 cm chef''s knife in high-carbon steel.',
     'Hearth', 'kitchen', 'PUBLISHED', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)),
    ('java-handbook', 'The Java Handbook',
     'A practical guide to modern Java, from records to virtual threads.',
     'Deepwater Press', 'books', 'PUBLISHED', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6));

-- A variant points at its product by id; the id is looked up by the product's key.
INSERT INTO variants (product_id, sku, name) VALUES
    ((SELECT id FROM products WHERE product_key = 'cotton-kurta'), 'KURTA-S', 'Size S'),
    ((SELECT id FROM products WHERE product_key = 'cotton-kurta'), 'KURTA-M', 'Size M'),
    ((SELECT id FROM products WHERE product_key = 'cotton-kurta'), 'KURTA-L', 'Size L'),
    ((SELECT id FROM products WHERE product_key = 'silk-scarf'), 'SCARF-RED', 'Red'),
    ((SELECT id FROM products WHERE product_key = 'silk-scarf'), 'SCARF-BLU', 'Blue'),
    ((SELECT id FROM products WHERE product_key = 'linen-shirt'), 'SHIRT-M', 'Size M'),
    ((SELECT id FROM products WHERE product_key = 'linen-shirt'), 'SHIRT-L', 'Size L'),
    ((SELECT id FROM products WHERE product_key = 'denim-jacket'), 'JACKET-M', 'Size M'),
    ((SELECT id FROM products WHERE product_key = 'denim-jacket'), 'JACKET-L', 'Size L'),
    ((SELECT id FROM products WHERE product_key = 'rain-jacket'), 'RAINCOAT-M', 'Size M'),
    ((SELECT id FROM products WHERE product_key = 'rain-jacket'), 'RAINCOAT-L', 'Size L'),
    ((SELECT id FROM products WHERE product_key = 'boom-speaker'), 'SPEAKER-BLK', 'Black'),
    ((SELECT id FROM products WHERE product_key = 'boom-speaker'), 'SPEAKER-BLU', 'Blue'),
    ((SELECT id FROM products WHERE product_key = 'studio-headphones'), 'HEADPHONES-BLK', 'Black'),
    ((SELECT id FROM products WHERE product_key = 'studio-headphones'), 'HEADPHONES-WHT', 'White'),
    ((SELECT id FROM products WHERE product_key = 'cast-iron-pan'), 'PAN-26', '26 cm'),
    ((SELECT id FROM products WHERE product_key = 'cast-iron-pan'), 'PAN-30', '30 cm'),
    ((SELECT id FROM products WHERE product_key = 'chef-knife'), 'KNIFE-20', '20 cm'),
    ((SELECT id FROM products WHERE product_key = 'java-handbook'), 'BOOK-JAVA-PB', 'Paperback'),
    ((SELECT id FROM products WHERE product_key = 'java-handbook'), 'BOOK-JAVA-HB', 'Hardcover');
