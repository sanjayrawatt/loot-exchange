CREATE TABLE trade_offers (
    offer_id        UUID PRIMARY KEY,
    proposer_id     VARCHAR(64)  NOT NULL,
    recipient_id    VARCHAR(64)  NOT NULL,
    proposer_coins  BIGINT       NOT NULL CHECK (proposer_coins >= 0),
    recipient_coins BIGINT       NOT NULL CHECK (recipient_coins >= 0),
    status          VARCHAR(24)  NOT NULL,
    reason          VARCHAR(200),
    idempotency_key VARCHAR(100) NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    expires_at      TIMESTAMPTZ  NOT NULL,
    deadline_at     TIMESTAMPTZ,
    attempts        INT          NOT NULL DEFAULT 0,
    version         BIGINT       NOT NULL,
    CONSTRAINT uq_offers_idempotency UNIQUE (proposer_id, idempotency_key),
    CONSTRAINT offer_between_two_players CHECK (proposer_id <> recipient_id)
);

CREATE INDEX idx_offers_recipient ON trade_offers (recipient_id, created_at DESC);
CREATE INDEX idx_offers_proposer ON trade_offers (proposer_id, created_at DESC);
CREATE INDEX idx_offers_due ON trade_offers (deadline_at)
    WHERE status IN ('ESCROWING_PROPOSER', 'OFFERED', 'ESCROWING_RECIPIENT', 'SWAPPING', 'RELEASING');

CREATE TABLE offer_reservations (
    reservation_id UUID PRIMARY KEY,
    offer_id       UUID        NOT NULL REFERENCES trade_offers (offer_id),
    side           VARCHAR(12) NOT NULL,
    item_id        UUID,
    coins          BIGINT      NOT NULL CHECK (coins >= 0),
    status         VARCHAR(12) NOT NULL,
    reason         VARCHAR(200),
    released       BOOLEAN     NOT NULL,
    CONSTRAINT uq_offer_item UNIQUE (offer_id, item_id)
);

CREATE INDEX idx_offer_reservations_offer ON offer_reservations (offer_id);

CREATE TABLE offer_legs (
    leg_id      UUID PRIMARY KEY,
    offer_id    UUID        NOT NULL REFERENCES trade_offers (offer_id),
    item_id     UUID,
    hold_id     UUID,
    coins       BIGINT      NOT NULL,
    from_player VARCHAR(64) NOT NULL,
    to_player   VARCHAR(64) NOT NULL,
    done        BOOLEAN     NOT NULL
);

CREATE INDEX idx_offer_legs_offer ON offer_legs (offer_id);
