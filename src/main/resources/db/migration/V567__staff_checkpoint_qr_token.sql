CREATE TABLE IF NOT EXISTS staff_checkpoint_qr_token (
    id            BIGSERIAL PRIMARY KEY,
    community_id  BIGINT       NOT NULL,
    location_id   BIGINT       NOT NULL,
    location_name VARCHAR(200),
    token_date    DATE         NOT NULL,
    token_hash    VARCHAR(64)  NOT NULL,
    created_at    TIMESTAMP    NOT NULL DEFAULT NOW(),

    CONSTRAINT uk_checkpoint_date UNIQUE (community_id, location_id, token_date)
);

CREATE INDEX IF NOT EXISTS idx_qr_hash_date ON staff_checkpoint_qr_token (token_hash, token_date);
