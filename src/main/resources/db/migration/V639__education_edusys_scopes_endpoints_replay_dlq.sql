-- EDU-015 Hardening (V639):
-- 1. Configurable vendor-confirmed endpoints (health_path, sync_path, endpoints_verified) instead of silent hardcoded /health & /api/v1/sync.
-- 2. Credential rotation/expiry tracking (credential_expires_at, last_rotated_at) and incremental cursor tracking (last_cursor).
-- 3. Webhook event replay protection table (education_edusys_webhook_events) with strict institution + event_id deduplication.
-- 4. Dead-letter queue table (education_edusys_dead_letters) for failed outbound sync records & operator reconciliation.

ALTER TABLE manacommunity.education_edusys_connectors
    ADD COLUMN IF NOT EXISTS health_path VARCHAR(200) NOT NULL DEFAULT '/health',
    ADD COLUMN IF NOT EXISTS sync_path VARCHAR(200) NOT NULL DEFAULT '/api/v1/sync',
    ADD COLUMN IF NOT EXISTS endpoints_verified BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS endpoints_verified_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS endpoints_verified_by BIGINT REFERENCES manacommunity.app_user(id),
    ADD COLUMN IF NOT EXISTS credential_expires_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS last_rotated_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS last_cursor VARCHAR(120);

CREATE TABLE IF NOT EXISTS manacommunity.education_edusys_webhook_events (
    id BIGSERIAL PRIMARY KEY,
    connector_id BIGINT NOT NULL REFERENCES manacommunity.education_edusys_connectors(id) ON DELETE CASCADE,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    event_id VARCHAR(160) NOT NULL,
    event_type VARCHAR(80) NOT NULL,
    payload_sha256 VARCHAR(64) NOT NULL,
    sync_run_id BIGINT REFERENCES manacommunity.education_edusys_sync_runs(id) ON DELETE SET NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_edusys_webhook_event UNIQUE (institution_id, event_id)
);

CREATE INDEX IF NOT EXISTS idx_edu_edusys_webhook_events_inst
    ON manacommunity.education_edusys_webhook_events (institution_id, community_id, received_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_edusys_dead_letters (
    id BIGSERIAL PRIMARY KEY,
    connector_id BIGINT NOT NULL REFERENCES manacommunity.education_edusys_connectors(id) ON DELETE CASCADE,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    sync_run_id BIGINT REFERENCES manacommunity.education_edusys_sync_runs(id) ON DELETE SET NULL,
    entity_type VARCHAR(40) NOT NULL,
    local_id BIGINT,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    error_message VARCHAR(500) NOT NULL,
    retry_count INT NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'RESOLVED', 'DISCARDED')),
    resolution_note VARCHAR(500),
    resolved_by BIGINT REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    resolved_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_edu_edusys_dlq_inst_status
    ON manacommunity.education_edusys_dead_letters (institution_id, community_id, status, created_at DESC);

DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_edusys_webhook_events',
        'education_edusys_dead_letters'
    ] LOOP
        EXECUTE format('ALTER TABLE manacommunity.%I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.%I', tbl);
        EXECUTE format(
            'CREATE POLICY tenant_community_isolation_policy ON manacommunity.%I ' ||
            'USING (community_id = manacommunity.current_tenant_community_id()) ' ||
            'WITH CHECK (community_id = manacommunity.current_tenant_community_id())',
            tbl
        );
    END LOOP;
END $$;
