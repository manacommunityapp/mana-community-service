CREATE TABLE IF NOT EXISTS chat_conversation (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    community_id BIGINT NOT NULL,
    type VARCHAR(20) NOT NULL,
    name VARCHAR(200),
    linked_entity_id BIGINT,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_message_at DATETIME,
    INDEX idx_conv_community (community_id, is_active)
);

CREATE TABLE IF NOT EXISTS chat_conversation_member (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(20) NOT NULL DEFAULT 'MEMBER',
    joined_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    last_read_message_id BIGINT,
    CONSTRAINT uk_conv_member UNIQUE (conversation_id, user_id),
    INDEX idx_member_user (user_id, is_active)
);

CREATE TABLE IF NOT EXISTS chat_message (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    sender_id BIGINT NOT NULL,
    message_type VARCHAR(20) NOT NULL,
    content TEXT,
    attachments_json TEXT,
    reply_to_message_id BIGINT,
    is_edited BOOLEAN NOT NULL DEFAULT FALSE,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    timestamp DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    edited_at DATETIME,
    INDEX idx_msg_conversation (conversation_id, is_deleted, timestamp)
);

CREATE TABLE IF NOT EXISTS chat_message_read_receipt (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    message_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    read_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_read_receipt UNIQUE (message_id, user_id),
    INDEX idx_receipt_message (message_id)
);
