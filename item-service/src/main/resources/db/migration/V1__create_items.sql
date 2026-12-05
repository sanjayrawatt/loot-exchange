CREATE TABLE item_types (
    type_id VARCHAR(64)  PRIMARY KEY,
    name    VARCHAR(100) NOT NULL,
    rarity  VARCHAR(20)  NOT NULL
);

CREATE TABLE items (
    item_id        UUID PRIMARY KEY,
    type_id        VARCHAR(64) NOT NULL REFERENCES item_types (type_id),
    owner_id       VARCHAR(64) NOT NULL,
    state          VARCHAR(20) NOT NULL,
    escrow_saga_id UUID,
    created_at     TIMESTAMPTZ NOT NULL,
    CONSTRAINT escrow_has_saga CHECK ((state = 'ESCROWED') = (escrow_saga_id IS NOT NULL))
);

CREATE INDEX idx_items_owner ON items (owner_id);

CREATE TABLE item_transfers (
    id          BIGSERIAL PRIMARY KEY,
    item_id     UUID        NOT NULL REFERENCES items (item_id),
    trade_id    UUID        NOT NULL UNIQUE,
    from_player VARCHAR(64) NOT NULL,
    to_player   VARCHAR(64) NOT NULL,
    at          TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_item_transfers_item ON item_transfers (item_id, id);

CREATE TABLE escrow_tombstones (
    saga_id UUID PRIMARY KEY,
    at      TIMESTAMPTZ NOT NULL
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
