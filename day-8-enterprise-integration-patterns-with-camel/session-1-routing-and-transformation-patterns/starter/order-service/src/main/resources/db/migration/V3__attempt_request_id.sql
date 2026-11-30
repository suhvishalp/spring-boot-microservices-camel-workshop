-- D6-S2 Lab 4: the audit trail remembers the request id of the request that wrote the entry, so a row in this
-- table can be found from a line in any service's log, and the other way round.
ALTER TABLE order_attempts ADD COLUMN request_id VARCHAR(64) NULL;

CREATE INDEX ix_order_attempts_request ON order_attempts (request_id);
