CREATE TABLE products (
    product_id VARCHAR(64) PRIMARY KEY,
    available  INT NOT NULL CHECK (available >= 0),
    reserved   INT NOT NULL CHECK (reserved >= 0)
);

CREATE TABLE reservations (
    order_id   UUID PRIMARY KEY,
    status     VARCHAR(20)  NOT NULL,
    reason     VARCHAR(200),
    updated_at TIMESTAMPTZ  NOT NULL
);

CREATE TABLE reservation_lines (
    order_id   UUID        NOT NULL REFERENCES reservations (order_id) ON DELETE CASCADE,
    product_id VARCHAR(64) NOT NULL,
    quantity   INT         NOT NULL CHECK (quantity > 0)
);

CREATE INDEX idx_reservation_lines_order_id ON reservation_lines (order_id);

CREATE TABLE outbox_messages (
    id           UUID PRIMARY KEY,
    topic        VARCHAR(100) NOT NULL,
    message_key  VARCHAR(100) NOT NULL,
    payload      TEXT         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL,
    published_at TIMESTAMPTZ
);

CREATE INDEX idx_outbox_unpublished ON outbox_messages (created_at) WHERE published_at IS NULL;

CREATE TABLE processed_messages (
    message_id   UUID PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL
);
