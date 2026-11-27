-- Stock for the twenty SKUs of the catalogue seed. Forty of most; two red scarves, so that "out of stock" is
-- easy to reach; none of the raincoat, which is not on sale yet.

INSERT INTO stock (sku, on_hand) VALUES
    ('KURTA-S', 40),
    ('KURTA-M', 40),
    ('KURTA-L', 40),
    ('SCARF-RED', 2),
    ('SCARF-BLU', 40),
    ('SHIRT-M', 40),
    ('SHIRT-L', 40),
    ('JACKET-M', 40),
    ('JACKET-L', 40),
    ('RAINCOAT-M', 0),
    ('RAINCOAT-L', 0),
    ('SPEAKER-BLK', 40),
    ('SPEAKER-BLU', 40),
    ('HEADPHONES-BLK', 40),
    ('HEADPHONES-WHT', 40),
    ('PAN-26', 40),
    ('PAN-30', 40),
    ('KNIFE-20', 40),
    ('BOOK-JAVA-PB', 40),
    ('BOOK-JAVA-HB', 5);
