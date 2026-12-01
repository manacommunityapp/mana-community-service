CREATE TABLE IF NOT EXISTS notification_outbox (
    id BIGSERIAL PRIMARY KEY,
    recipient_id BIGINT NOT NULL,
    template_code VARCHAR(100) NOT NULL,
    channel VARCHAR(20) NOT NULL,
    priority VARCHAR(10) NOT NULL,
    category VARCHAR(20) NOT NULL,
    template_data TEXT,
    deduplication_key VARCHAR(100),
    content_hash VARCHAR(64),
    status VARCHAR(20) NOT NULL DEFAULT 'QUEUED',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at TIMESTAMP,
    attempt_count INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP,
    community_id BIGINT
);

CREATE INDEX IF NOT EXISTS idx_outbox_status_priority ON notification_outbox (status, priority, created_at);
CREATE INDEX IF NOT EXISTS idx_outbox_recipient ON notification_outbox (recipient_id, status);
CREATE INDEX IF NOT EXISTS idx_outbox_dedup_key ON notification_outbox (deduplication_key);

CREATE TABLE IF NOT EXISTS notification_attempt (
    id BIGSERIAL PRIMARY KEY,
    outbox_id BIGINT NOT NULL,
    channel VARCHAR(20) NOT NULL,
    attempt_number INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    provider_response VARCHAR(2000),
    provider_message_id VARCHAR(200),
    timestamp TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_attempt_outbox ON notification_attempt (outbox_id);

CREATE TABLE IF NOT EXISTS in_app_notification (
    id BIGSERIAL PRIMARY KEY,
    recipient_id BIGINT NOT NULL,
    title VARCHAR(500) NOT NULL,
    body TEXT,
    category VARCHAR(20),
    deep_link VARCHAR(500),
    deduplication_key VARCHAR(100),
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_at TIMESTAMP,
    outbox_id BIGINT
);

CREATE INDEX IF NOT EXISTS idx_inapp_recipient ON in_app_notification (recipient_id, is_read);
