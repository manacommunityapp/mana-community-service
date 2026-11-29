CREATE TABLE IF NOT EXISTS notification_preference (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    channel VARCHAR(20) NOT NULL,
    category VARCHAR(20) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    quiet_hours_start TIME,
    quiet_hours_end TIME,
    dnd_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uk_pref_user_channel_category UNIQUE (user_id, channel, category)
);
