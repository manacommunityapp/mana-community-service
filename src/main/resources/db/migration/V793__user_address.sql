-- V793: Create manacommunity.user_address matching UserAddress entity
-- and Liquibase 202612270300-user-address
CREATE TABLE IF NOT EXISTS manacommunity.user_address (
    id            BIGSERIAL      PRIMARY KEY,
    user_id       BIGINT         NOT NULL,
    label         VARCHAR(40)    NOT NULL DEFAULT 'HOME',
    address_type  VARCHAR(32)    NOT NULL DEFAULT 'INDEPENDENT_HOUSE',
    address_line1 VARCHAR(255)   NOT NULL,
    address_line2 VARCHAR(255),
    landmark      VARCHAR(150),
    area          VARCHAR(120),
    city          VARCHAR(100)   NOT NULL,
    state         VARCHAR(100)   NOT NULL,
    pincode       VARCHAR(12)    NOT NULL,
    latitude      NUMERIC(10, 7),
    longitude     NUMERIC(10, 7),
    is_default    BOOLEAN        NOT NULL DEFAULT FALSE,
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMPTZ    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_user_address_user_default
    ON manacommunity.user_address (user_id, is_default DESC);

CREATE INDEX IF NOT EXISTS idx_user_address_pincode
    ON manacommunity.user_address (pincode);
