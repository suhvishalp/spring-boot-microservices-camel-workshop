-- From D4-S1 an order's stock is reserved in inventory-service. The order remembers the reservation by its id.
-- An id, and no foreign key: the reservation is a row in another service's database.

ALTER TABLE orders ADD COLUMN reservation_id VARCHAR(36) NULL;
