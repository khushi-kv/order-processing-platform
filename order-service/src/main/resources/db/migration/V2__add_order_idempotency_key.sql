-- The key the client sends with each "Place order" click; a repeated key is the same click again
ALTER TABLE orders ADD COLUMN idempotency_key VARCHAR(100);

-- Orders placed before this change never had a key; give each its own so the column can be required
UPDATE orders SET idempotency_key = 'before-v2-' || id;

ALTER TABLE orders ALTER COLUMN idempotency_key SET NOT NULL;

-- One order per key per customer, even when two clicks arrive at the same instant
ALTER TABLE orders ADD CONSTRAINT uq_orders_user_id_idempotency_key UNIQUE (user_id, idempotency_key);
