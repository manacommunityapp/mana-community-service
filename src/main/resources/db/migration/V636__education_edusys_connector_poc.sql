-- EDU-015: External EduSys Integration Proof of Concept
-- Creates tenant-isolated connector configuration, bidirectional sync run audit logs,
-- external-ID mapping registry, and fail-closed RLS + SECURITY DEFINER webhook lookup.

CREATE TABLE manacommunity.education_edusys_connectors (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    tenant_code VARCHAR(80) NOT NULL,
    base_url VARCHAR(500) NOT NULL DEFAULT 'sandbox://edusys.local',
    api_key_hash VARCHAR(128),
    api_key_masked VARCHAR(64),
    webhook_secret VARCHAR(160) NOT NULL,
    sync_mode VARCHAR(20) NOT NULL DEFAULT 'DRY_RUN' CHECK (sync_mode IN ('DRY_RUN', 'LIVE')),
    enabled_scopes VARCHAR(200) NOT NULL DEFAULT 'STUDENTS,ATTENDANCE,FEES,MARKS',
    status VARCHAR(20) NOT NULL DEFAULT 'CONFIGURED' CHECK (status IN ('CONFIGURED', 'CONNECTED', 'ERROR', 'PAUSED')),
    last_tested_at TIMESTAMPTZ,
    last_synced_at TIMESTAMPTZ,
    last_error VARCHAR(500),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_edusys_connector_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_edu_edusys_connector_inst UNIQUE (institution_id)
);

CREATE TABLE manacommunity.education_edusys_external_mappings (
    id BIGSERIAL PRIMARY KEY,
    connector_id BIGINT NOT NULL REFERENCES manacommunity.education_edusys_connectors(id) ON DELETE CASCADE,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    entity_type VARCHAR(40) NOT NULL CHECK (entity_type IN ('STUDENT', 'ATTENDANCE', 'FEE_INVOICE', 'EXAM_MARK')),
    local_id BIGINT NOT NULL,
    external_id VARCHAR(120) NOT NULL,
    last_synced_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_edusys_ext_id UNIQUE (institution_id, entity_type, external_id),
    CONSTRAINT uq_edu_edusys_local_id UNIQUE (institution_id, entity_type, local_id)
);

CREATE TABLE manacommunity.education_edusys_sync_runs (
    id BIGSERIAL PRIMARY KEY,
    connector_id BIGINT NOT NULL REFERENCES manacommunity.education_edusys_connectors(id) ON DELETE CASCADE,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    direction VARCHAR(30) NOT NULL CHECK (direction IN ('EXPORT_TO_EDUSYS', 'IMPORT_FROM_EDUSYS', 'WEBHOOK_INGEST')),
    entity_scope VARCHAR(40) NOT NULL,
    dry_run BOOLEAN NOT NULL DEFAULT TRUE,
    status VARCHAR(25) NOT NULL CHECK (status IN ('DRY_RUN_READY', 'SUCCESS', 'PARTIAL', 'FAILED')),
    records_processed INT NOT NULL DEFAULT 0,
    records_succeeded INT NOT NULL DEFAULT 0,
    records_failed INT NOT NULL DEFAULT 0,
    diff_summary JSONB NOT NULL DEFAULT '{}'::jsonb,
    error_message VARCHAR(500),
    triggered_by BIGINT REFERENCES manacommunity.app_user(id),
    started_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    finished_at TIMESTAMPTZ
);

CREATE INDEX idx_edu_edusys_runs_inst ON manacommunity.education_edusys_sync_runs
    (institution_id, community_id, started_at DESC);

CREATE OR REPLACE FUNCTION manacommunity.education_edusys_connector_lookup(p_institution_id BIGINT)
RETURNS TABLE (
    connector_id BIGINT,
    community_id BIGINT,
    tenant_code VARCHAR,
    base_url VARCHAR,
    webhook_secret VARCHAR,
    sync_mode VARCHAR,
    status VARCHAR,
    created_by BIGINT
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT c.id AS connector_id,
           c.community_id,
           c.tenant_code,
           c.base_url,
           c.webhook_secret,
           c.sync_mode,
           c.status,
           c.created_by
    FROM manacommunity.education_edusys_connectors c
    WHERE c.institution_id = p_institution_id
    LIMIT 1;
$$;
GRANT EXECUTE ON FUNCTION manacommunity.education_edusys_connector_lookup(BIGINT) TO PUBLIC;

DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_edusys_connectors',
        'education_edusys_external_mappings',
        'education_edusys_sync_runs'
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
