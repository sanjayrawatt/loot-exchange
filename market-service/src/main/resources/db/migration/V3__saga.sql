ALTER TABLE orders
    ADD COLUMN cancel_reason          VARCHAR(200),
    ADD COLUMN deadline_at            TIMESTAMPTZ,
    ADD COLUMN awaiting_stock_release BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN awaiting_refund        BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN payment_id             UUID,
    ADD COLUMN compensation_attempts  INT     NOT NULL DEFAULT 0;

CREATE INDEX idx_orders_open_deadline ON orders (deadline_at)
    WHERE status IN ('PENDING', 'STOCK_RESERVED', 'CANCELLING');

CREATE TABLE order_events (
    id           BIGSERIAL PRIMARY KEY,
    order_id     UUID         NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    at           TIMESTAMPTZ  NOT NULL,
    description  VARCHAR(300) NOT NULL,
    status_after VARCHAR(20)  NOT NULL
);

CREATE INDEX idx_order_events_order_id ON order_events (order_id, id);
