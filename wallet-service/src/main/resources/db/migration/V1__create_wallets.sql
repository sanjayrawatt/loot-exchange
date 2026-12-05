CREATE TABLE wallets (
    player_id VARCHAR(64) PRIMARY KEY,
    available BIGINT NOT NULL CHECK (available >= 0),
    held      BIGINT NOT NULL CHECK (held >= 0)
);

CREATE TABLE holds (
    hold_id    UUID PRIMARY KEY,
    player_id  VARCHAR(64),
    amount     BIGINT      NOT NULL CHECK (amount >= 0),
    status     VARCHAR(20) NOT NULL,
    reason     VARCHAR(200),
    trade_id   UUID UNIQUE,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE ledger_entries (
    id              BIGSERIAL PRIMARY KEY,
    ref_id          UUID        NOT NULL,
    player_id       VARCHAR(64) NOT NULL,
    available_delta BIGINT      NOT NULL,
    held_delta      BIGINT      NOT NULL,
    reason          VARCHAR(40) NOT NULL,
    at              TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_ledger_player ON ledger_entries (player_id, id);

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
