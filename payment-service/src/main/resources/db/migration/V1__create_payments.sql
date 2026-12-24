-- One row per order: the result of charging it. Rows are only added, never changed.
CREATE TABLE payments (
    id             BIGSERIAL      PRIMARY KEY,
    -- No foreign key: orders live in order_db. UNIQUE = an order is never charged twice
    order_id       BIGINT         NOT NULL UNIQUE,
    amount         NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    -- The database refuses any status the code doesn't know about
    status         VARCHAR(20)    NOT NULL CHECK (status IN ('SUCCEEDED', 'FAILED')),
    -- The gateway's reference for a successful charge (needed for refunds later)
    transaction_id VARCHAR(100),
    -- Why the gateway declined it
    failure_reason VARCHAR(255),
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    -- A success always has a transaction id, a failure always has a reason
    CHECK ((status = 'SUCCEEDED') = (transaction_id IS NOT NULL)),
    CHECK ((status = 'FAILED') = (failure_reason IS NOT NULL))
);
