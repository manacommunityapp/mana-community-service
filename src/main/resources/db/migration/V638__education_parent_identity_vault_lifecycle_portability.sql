-- Improvements 1-5:
-- 1. Institution-independent parent identity helper (education_parent_children_directory)
-- 2. Education document vault versioning, expiry & download/access audit (education_student_document_audit)
-- 3. Institution data portability audit trail (education_data_export_logs)

CREATE OR REPLACE FUNCTION manacommunity.education_parent_children_directory(p_guardian_user_id BIGINT)
RETURNS TABLE (
    id BIGINT,
    student_id BIGINT,
    institution_id BIGINT,
    institution_name VARCHAR,
    institution_community_id BIGINT,
    student_code VARCHAR,
    admission_number VARCHAR,
    given_name VARCHAR,
    family_name VARCHAR,
    preferred_name VARCHAR,
    status VARCHAR,
    relationship VARCHAR,
    is_primary_contact BOOLEAN,
    branch_name VARCHAR
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT s.id AS id,
           s.id AS student_id,
           s.institution_id,
           i.name AS institution_name,
           i.community_id AS institution_community_id,
           s.student_code,
           s.admission_number,
           s.given_name,
           s.family_name,
           s.preferred_name,
           s.status,
           g.relationship,
           g.is_primary_contact,
           b.name AS branch_name
    FROM manacommunity.education_student_guardians g
    JOIN manacommunity.education_students s
      ON s.id = g.student_id AND s.institution_id = g.institution_id AND s.community_id = g.community_id
    JOIN manacommunity.education_institutions i
      ON i.id = s.institution_id AND i.community_id = s.community_id
    JOIN manacommunity.education_branches b
      ON b.id = s.branch_id AND b.institution_id = s.institution_id AND b.community_id = s.community_id
    WHERE g.guardian_user_id = p_guardian_user_id
      AND g.status = 'ACTIVE'
      AND g.portal_access = TRUE
    ORDER BY g.is_primary_contact DESC, i.name, s.given_name, s.family_name;
$$;

REVOKE ALL ON FUNCTION manacommunity.education_parent_children_directory(BIGINT) FROM PUBLIC;
DO $$
DECLARE
    role_name TEXT;
BEGIN
    EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_children_directory(BIGINT) TO %I', current_user);
    FOREACH role_name IN ARRAY ARRAY['postgres', 'manacommunity', 'manacommunity_app', 'mana_app'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
            EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_children_directory(BIGINT) TO %I', role_name);
        END IF;
    END LOOP;
END $$;

ALTER TABLE manacommunity.education_student_documents
    ADD COLUMN IF NOT EXISTS version_number INT NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS previous_document_id BIGINT REFERENCES manacommunity.education_student_documents(id),
    ADD COLUMN IF NOT EXISTS is_latest BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS expires_at DATE,
    ADD COLUMN IF NOT EXISTS issuer VARCHAR(160);

CREATE INDEX IF NOT EXISTS idx_edu_student_docs_latest
    ON manacommunity.education_student_documents (institution_id, community_id, student_id, document_type, is_latest);

CREATE TABLE IF NOT EXISTS manacommunity.education_student_document_audit (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    document_id BIGINT NOT NULL REFERENCES manacommunity.education_student_documents(id) ON DELETE CASCADE,
    student_id BIGINT NOT NULL,
    actor_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    action VARCHAR(30) NOT NULL CHECK (action IN ('UPLOAD', 'VERSION', 'VIEW', 'DOWNLOAD', 'APPROVE', 'REJECT', 'REVOKE')),
    note VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_doc_audit_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_edu_doc_audit_doc
    ON manacommunity.education_student_document_audit (institution_id, community_id, student_id, created_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_data_export_logs (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    export_format VARCHAR(20) NOT NULL DEFAULT 'JSON',
    included_scopes VARCHAR(300) NOT NULL,
    record_count INT NOT NULL DEFAULT 0,
    exported_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    exported_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_export_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_student_document_audit',
        'education_data_export_logs'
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
