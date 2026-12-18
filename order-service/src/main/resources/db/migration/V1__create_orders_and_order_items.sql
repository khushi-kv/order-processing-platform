CREATE TABLE orders (
    id            BIGSERIAL      PRIMARY KEY,
    -- Who placed the order. No foreign key: users live in user_db
    user_id       BIGINT         NOT NULL,
    -- The database refuses any status the code doesn't know about
    status        VARCHAR(20)    NOT NULL
                  CHECK (status IN ('CREATED', 'STOCK_RESERVED', 'CONFIRMED', 'CANCELLED')),
    -- Unknown until Product reserves the stock and sends back its prices (stock-reserved)
    total_amount  NUMERIC(12, 2) CHECK (total_amount > 0),
    -- Why it was cancelled ("Out of stock", "Payment failed", "Cancelled by customer")
    cancel_reason VARCHAR(255),
    -- Optimistic locking (@Version): the cancel API and a Kafka listener can't overwrite each other
    version       BIGINT         NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ    NOT NULL DEFAULT now(),
    -- A cancelled order always says why; any other order never has a reason
    CHECK ((status = 'CANCELLED') = (cancel_reason IS NOT NULL))
);

-- "My orders, newest first"
CREATE INDEX idx_orders_user_id_created_at ON orders (user_id, created_at DESC);

CREATE TABLE order_items (
    id         BIGSERIAL      PRIMARY KEY,
    order_id   BIGINT         NOT NULL REFERENCES orders (id),
    -- No foreign key: products live in product_db
    product_id BIGINT         NOT NULL,
    quantity   INTEGER        NOT NULL CHECK (quantity > 0),
    -- Price frozen by Product at reservation time; empty until stock-reserved arrives
    unit_price NUMERIC(12, 2) CHECK (unit_price > 0),
    -- One line per product per order (duplicates are merged); also the index for an order's lines
    UNIQUE (order_id, product_id)
);
