CREATE TABLE wallets (
    customer_id   VARCHAR(64) PRIMARY KEY,
    balance_paise BIGINT NOT NULL CHECK (balance_paise >= 0)
);

CREATE TABLE payments (
    order_id     UUID PRIMARY KEY,
    payment_id   UUID         NOT NULL UNIQUE,
    customer_id  VARCHAR(64),
    amount_paise BIGINT       NOT NULL CHECK (amount_paise >= 0),
    status       VARCHAR(20)  NOT NULL,
    reason       VARCHAR(200),
    updated_at   TIMESTAMPTZ  NOT NULL
);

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
