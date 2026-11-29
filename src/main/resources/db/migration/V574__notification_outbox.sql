CREATE TABLE IF NOT EXISTS notification_outbox (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    recipient_id BIGINT NOT NULL,
    template_code VARCHAR(100) NOT NULL,
    channel VARCHAR(20) NOT NULL,
    priority VARCHAR(10) NOT NULL,
    category VARCHAR(20) NOT NULL,
    template_data TEXT,
    deduplication_key VARCHAR(100),
    content_hash VARCHAR(64),
    status VARCHAR(20) NOT NULL DEFAULT 'QUEUED',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at DATETIME,
    attempt_count INT NOT NULL DEFAULT 0,
    next_attempt_at DATETIME,
    community_id BIGINT,
    INDEX idx_outbox_status_priority (status, priority, created_at),
    INDEX idx_outbox_recipient (recipient_id, status),
    INDEX idx_outbox_dedup_key (deduplication_key)
);

CREATE TABLE IF NOT EXISTS notification_attempt (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    outbox_id BIGINT NOT NULL,
    channel VARCHAR(20) NOT NULL,
    attempt_number INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    provider_response VARCHAR(2000),
    provider_message_id VARCHAR(200),
    timestamp DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_attempt_outbox (outbox_id)
);

CREATE TABLE IF NOT EXISTS in_app_notification (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    recipient_id BIGINT NOT NULL,
    title VARCHAR(500) NOT NULL,
    body TEXT,
    category VARCHAR(20),
    deep_link VARCHAR(500),
    deduplication_key VARCHAR(100),
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    read_at DATETIME,
    outbox_id BIGINT,
    INDEX idx_inapp_recipient (recipient_id, is_read)
);
