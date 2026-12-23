ALTER TABLE orders ADD COLUMN identity_bound boolean NOT NULL DEFAULT false;
ALTER TABLE orders DROP CONSTRAINT orders_idempotency_key_key;
CREATE UNIQUE INDEX orders_idempotency_owner_idx
    ON orders(identity_bound, customer_id, idempotency_key) NULLS NOT DISTINCT
    WHERE idempotency_key IS NOT NULL;
