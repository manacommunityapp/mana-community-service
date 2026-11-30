-- V573: Partner API key scopes, persistent daily quotas, sandbox isolation, and Exotel call session store.

ALTER TABLE partner_webhook_keys ADD COLUMN IF NOT EXISTS scopes VARCHAR(500) NOT NULL DEFAULT 'delivery:write,hardware:sync';
ALTER TABLE partner_webhook_keys ADD COLUMN IF NOT EXISTS daily_quota INT NOT NULL DEFAULT 10000;
ALTER TABLE partner_webhook_keys ADD COLUMN IF NOT EXISTS rate_limit_per_sec INT NOT NULL DEFAULT 60;
ALTER TABLE partner_webhook_keys ADD COLUMN IF NOT EXISTS environment VARCHAR(16) NOT NULL DEFAULT 'LIVE';
ALTER TABLE partner_webhook_keys ADD COLUMN IF NOT EXISTS allowed_community_ids VARCHAR(500);
ALTER TABLE partner_webhook_keys ADD COLUMN IF NOT EXISTS expires_at TIMESTAMP;

CREATE TABLE IF NOT EXISTS partner_api_usage_daily (
    id BIGSERIAL PRIMARY KEY,
    partner_id VARCHAR(64) NOT NULL,
    usage_date DATE NOT NULL,
    request_count BIGINT NOT NULL DEFAULT 0,
    rejected_count BIGINT NOT NULL DEFAULT 0,
    last_request_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_partner_usage_daily UNIQUE (partner_id, usage_date)
);

CREATE INDEX IF NOT EXISTS idx_partner_usage_daily_partner_date
    ON partner_api_usage_daily (partner_id, usage_date);

CREATE TABLE IF NOT EXISTS exotel_call_session (
    id BIGSERIAL PRIMARY KEY,
    call_sid VARCHAR(128) NOT NULL UNIQUE,
    community_id BIGINT,
    flat_id BIGINT,
    from_number VARCHAR(32) NOT NULL,
    to_number VARCHAR(32) NOT NULL,
    virtual_number VARCHAR(32),
    direction VARCHAR(24) NOT NULL DEFAULT 'OUTBOUND_BRIDGE',
    status VARCHAR(32) NOT NULL DEFAULT 'INITIATED',
    duration_seconds INT NOT NULL DEFAULT 0,
    recording_url VARCHAR(512),
    provider VARCHAR(32) NOT NULL DEFAULT 'EXOTEL',
    routing_mode VARCHAR(32) NOT NULL DEFAULT 'IVR_PRIMARY',
    raw_payload TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_exotel_call_community ON exotel_call_session (community_id, created_at DESC);
