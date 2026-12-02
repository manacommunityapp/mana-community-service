-- Security & Outbound Auth Hardening for EDU-015 EduSys Connector (V636 remediation):
-- 1. Encrypt webhook secrets (webhook_secret_enc + webhook_secret_masked) AND outbound API keys
--    (api_key_enc via FieldEncryptionService AES-256-GCM + optional api_key_secret_ref, plus agreed auth_scheme/header)
--    so outbound /health & /api/v1/sync requests authenticate properly without relying on one-way api_key_hash.
-- 2. Drop NOT NULL on legacy plaintext webhook_secret so new/updated connectors never persist plaintext secrets.
-- 3. Remove secret fields from SECURITY DEFINER education_edusys_connector_lookup(BIGINT).
-- 4. Revoke EXECUTE FROM PUBLIC and grant EXECUTE strictly to the application database role.

ALTER TABLE manacommunity.education_edusys_connectors
    ADD COLUMN IF NOT EXISTS webhook_secret_enc TEXT,
    ADD COLUMN IF NOT EXISTS webhook_secret_masked VARCHAR(64),
    ADD COLUMN IF NOT EXISTS api_key_enc TEXT,
    ADD COLUMN IF NOT EXISTS api_key_secret_ref VARCHAR(260),
    ADD COLUMN IF NOT EXISTS auth_scheme VARCHAR(32) NOT NULL DEFAULT 'BEARER',
    ADD COLUMN IF NOT EXISTS auth_header_name VARCHAR(80) NOT NULL DEFAULT 'Authorization';

ALTER TABLE manacommunity.education_edusys_connectors
    ALTER COLUMN webhook_secret DROP NOT NULL;

REVOKE ALL ON FUNCTION manacommunity.education_edusys_connector_lookup(BIGINT) FROM PUBLIC;
DROP FUNCTION IF EXISTS manacommunity.education_edusys_connector_lookup(BIGINT);

CREATE FUNCTION manacommunity.education_edusys_connector_lookup(p_institution_id BIGINT)
RETURNS TABLE (
    connector_id BIGINT,
    community_id BIGINT,
    status VARCHAR,
    sync_mode VARCHAR
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT c.id AS connector_id,
           c.community_id,
           c.status,
           c.sync_mode
    FROM manacommunity.education_edusys_connectors c
    WHERE c.institution_id = p_institution_id
    LIMIT 1;
$$;

REVOKE ALL ON FUNCTION manacommunity.education_edusys_connector_lookup(BIGINT) FROM PUBLIC;

DO $$
DECLARE
    role_name TEXT;
BEGIN
    EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_edusys_connector_lookup(BIGINT) TO %I', current_user);
    FOREACH role_name IN ARRAY ARRAY['postgres', 'manacommunity', 'manacommunity_app', 'mana_app'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
            EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_edusys_connector_lookup(BIGINT) TO %I', role_name);
        END IF;
    END LOOP;
END $$;
