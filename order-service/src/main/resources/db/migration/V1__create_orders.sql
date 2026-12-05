CREATE TABLE orders (
    id              UUID PRIMARY KEY,
    customer_id     VARCHAR(64)  NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    total_paise     BIGINT       NOT NULL CHECK (total_paise >= 0),
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    version         BIGINT       NOT NULL,
    CONSTRAINT uq_orders_customer_idempotency_key UNIQUE (customer_id, idempotency_key)
);

CREATE INDEX idx_orders_customer_created ON orders (customer_id, created_at DESC);

CREATE TABLE order_items (
    id               BIGSERIAL PRIMARY KEY,
    order_id         UUID        NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    product_id       VARCHAR(64) NOT NULL,
    quantity         INT         NOT NULL CHECK (quantity > 0),
    unit_price_paise BIGINT      NOT NULL CHECK (unit_price_paise >= 0)
);

CREATE INDEX idx_order_items_order_id ON order_items (order_id);
