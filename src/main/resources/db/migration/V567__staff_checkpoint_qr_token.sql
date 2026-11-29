CREATE TABLE IF NOT EXISTS staff_checkpoint_qr_token (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    community_id   BIGINT       NOT NULL,
    location_id    BIGINT       NOT NULL,
    location_name  VARCHAR(200),
    token_date     DATE         NOT NULL,
    token_hash     VARCHAR(64)  NOT NULL,
    created_at     DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    CONSTRAINT uk_checkpoint_date UNIQUE (community_id, location_id, token_date),
    INDEX idx_qr_hash_date (token_hash, token_date)
);
