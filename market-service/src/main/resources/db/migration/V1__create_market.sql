CREATE TABLE listings (
    listing_id      UUID PRIMARY KEY,
    seller_id       VARCHAR(64)  NOT NULL,
    item_id         UUID         NOT NULL,
    item_type       VARCHAR(64),
    price           BIGINT       NOT NULL CHECK (price > 0),
    status          VARCHAR(20)  NOT NULL,
    reason          VARCHAR(200),
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    deadline_at     TIMESTAMPTZ,
    attempts        INT          NOT NULL DEFAULT 0,
    version         BIGINT       NOT NULL,
    CONSTRAINT uq_listings_idempotency UNIQUE (seller_id, idempotency_key)
);

CREATE INDEX idx_listings_book ON listings (item_type, price, created_at) WHERE status = 'OPEN';
CREATE INDEX idx_listings_due ON listings (deadline_at) WHERE status IN ('PENDING_ESCROW', 'CANCELLING');

CREATE TABLE buy_orders (
    buy_order_id    UUID PRIMARY KEY,
    buyer_id        VARCHAR(64)  NOT NULL,
    item_type       VARCHAR(64)  NOT NULL,
    max_price       BIGINT       NOT NULL CHECK (max_price > 0),
    status          VARCHAR(20)  NOT NULL,
    reason          VARCHAR(200),
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    deadline_at     TIMESTAMPTZ,
    attempts        INT          NOT NULL DEFAULT 0,
    version         BIGINT       NOT NULL,
    CONSTRAINT uq_buy_orders_idempotency UNIQUE (buyer_id, idempotency_key)
);

CREATE INDEX idx_buy_orders_book ON buy_orders (item_type, max_price DESC, created_at) WHERE status = 'OPEN';
CREATE INDEX idx_buy_orders_due ON buy_orders (deadline_at) WHERE status IN ('PENDING_HOLD', 'CANCELLING');

CREATE TABLE trades (
    trade_id         UUID PRIMARY KEY,
    listing_id       UUID        NOT NULL UNIQUE REFERENCES listings (listing_id),
    buy_order_id     UUID        NOT NULL UNIQUE REFERENCES buy_orders (buy_order_id),
    item_id          UUID        NOT NULL,
    item_type        VARCHAR(64) NOT NULL,
    seller_id        VARCHAR(64) NOT NULL,
    buyer_id         VARCHAR(64) NOT NULL,
    price            BIGINT      NOT NULL,
    fee              BIGINT      NOT NULL,
    status           VARCHAR(20) NOT NULL,
    item_transferred BOOLEAN     NOT NULL,
    funds_captured   BOOLEAN     NOT NULL,
    reason           VARCHAR(200),
    created_at       TIMESTAMPTZ NOT NULL,
    settled_at       TIMESTAMPTZ,
    deadline_at      TIMESTAMPTZ,
    attempts         INT         NOT NULL DEFAULT 0,
    version          BIGINT      NOT NULL
);

CREATE INDEX idx_trades_type_time ON trades (item_type, created_at DESC);
CREATE INDEX idx_trades_due ON trades (deadline_at) WHERE status = 'SETTLING';

CREATE TABLE market_events (
    id           BIGSERIAL PRIMARY KEY,
    subject_id   UUID         NOT NULL,
    at           TIMESTAMPTZ  NOT NULL,
    description  VARCHAR(300) NOT NULL,
    status_after VARCHAR(20)  NOT NULL
);

CREATE INDEX idx_market_events_subject ON market_events (subject_id, id);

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
