-- D7-S2 Lab 5: the name of the store, which the route that receives the order event asks the catalogue for.
-- NULL when the catalogue did not answer: the confirmation is sent without it.
ALTER TABLE order_confirmations ADD COLUMN store_name VARCHAR(100) NULL;
