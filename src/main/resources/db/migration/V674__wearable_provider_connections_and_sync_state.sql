-- HealthGuard wearable provider connections, encrypted OAuth token storage, and sync state

CREATE TABLE IF NOT EXISTS manacommunity.wearable_provider_connection (
    id                      BIGSERIAL PRIMARY KEY,
    user_id                 BIGINT       NOT NULL,
    provider                VARCHAR(40)  NOT NULL,
    connection_mode         VARCHAR(32)  NOT NULL,
    status                  VARCHAR(32)  NOT NULL DEFAULT 'DISCONNECTED',
    external_user_id        VARCHAR(160),
    access_token_enc        TEXT,
    refresh_token_enc       TEXT,
    token_expires_at        TIMESTAMPTZ,
    granted_scopes          TEXT,
    sync_cursor             VARCHAR(255),
    last_sync_started_at    TIMESTAMPTZ,
    last_synced_at          TIMESTAMPTZ,
    last_sync_status        VARCHAR(32),
    last_sync_error         VARCHAR(500),
    records_synced_total    BIGINT       NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at              TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_wearable_provider_conn_user_prov UNIQUE (user_id, provider),
    CONSTRAINT fk_wearable_provider_conn_user FOREIGN KEY (user_id) REFERENCES manacommunity.app_user(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_wearable_provider_conn_user
    ON manacommunity.wearable_provider_connection (user_id, status);

CREATE INDEX IF NOT EXISTS idx_wearable_provider_conn_ext
    ON manacommunity.wearable_provider_connection (provider, external_user_id);

CREATE INDEX IF NOT EXISTS idx_health_observation_user_provider_time
    ON manacommunity.health_observation (user_id, provider, started_at DESC);
