-- Education P2 gap (Vikku parity): document templates, generated documents with tamper-evident signatures, and expiry tracking.

CREATE TABLE IF NOT EXISTS manacommunity.education_document_templates (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    code VARCHAR(40) NOT NULL,
    title VARCHAR(160) NOT NULL,
    doc_type VARCHAR(24) NOT NULL
        CHECK (doc_type IN ('BONAFIDE','TRANSFER_CERTIFICATE','NOC','CHARACTER','FEE_CERTIFICATE','STAFF_LETTER','CUSTOM')),
    subject_type VARCHAR(8) NOT NULL CHECK (subject_type IN ('STUDENT','STAFF')),
    body TEXT NOT NULL CHECK (char_length(body) BETWEEN 20 AND 8000),
    requires_signature BOOLEAN NOT NULL DEFAULT TRUE,
    signer_role VARCHAR(20) NOT NULL DEFAULT 'PRINCIPAL',
    validity_days INTEGER CHECK (validity_days IS NULL OR validity_days > 0),
    version INTEGER NOT NULL DEFAULT 1,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_doc_tpl_code UNIQUE (institution_id, code),
    CONSTRAINT uq_edu_doc_tpl_scope UNIQUE (id, institution_id, community_id),
    CONSTRAINT fk_edu_doc_tpl_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS manacommunity.education_generated_documents (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    template_id BIGINT NOT NULL,
    template_version INTEGER NOT NULL,
    doc_number VARCHAR(40) NOT NULL,
    doc_type VARCHAR(24) NOT NULL,
    title VARCHAR(160) NOT NULL,
    subject_type VARCHAR(8) NOT NULL CHECK (subject_type IN ('STUDENT','STAFF')),
    student_id BIGINT,
    staff_user_id BIGINT REFERENCES manacommunity.app_user(id),
    rendered_text TEXT NOT NULL,
    data_snapshot JSONB NOT NULL DEFAULT '{}'::jsonb,
    content_hash CHAR(64) NOT NULL,
    verification_token CHAR(48) NOT NULL,
    status VARCHAR(18) NOT NULL DEFAULT 'PENDING_SIGNATURE'
        CHECK (status IN ('PENDING_SIGNATURE','ISSUED','REVOKED')),
    issued_on DATE,
    expires_on DATE,
    expiry_notified_at TIMESTAMPTZ,
    generated_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    revoked_by BIGINT REFERENCES manacommunity.app_user(id),
    revoked_at TIMESTAMPTZ,
    revoke_reason VARCHAR(300),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_edu_gen_doc_subject CHECK (
        (subject_type = 'STUDENT' AND student_id IS NOT NULL AND staff_user_id IS NULL)
        OR (subject_type = 'STAFF' AND staff_user_id IS NOT NULL AND student_id IS NULL)),
    CONSTRAINT uq_edu_gen_doc_number UNIQUE (institution_id, doc_number),
    CONSTRAINT uq_edu_gen_doc_token UNIQUE (verification_token),
    CONSTRAINT uq_edu_gen_doc_scope UNIQUE (id, institution_id, community_id),
    CONSTRAINT fk_edu_gen_doc_template FOREIGN KEY (template_id, institution_id, community_id)
        REFERENCES manacommunity.education_document_templates(id, institution_id, community_id),
    CONSTRAINT fk_edu_gen_doc_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id)
);
CREATE INDEX IF NOT EXISTS idx_edu_gen_doc_student ON manacommunity.education_generated_documents (institution_id, community_id, student_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_edu_gen_doc_status ON manacommunity.education_generated_documents (institution_id, community_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_edu_gen_doc_expiry ON manacommunity.education_generated_documents (institution_id, community_id, expires_on)
    WHERE status = 'ISSUED' AND expires_on IS NOT NULL;

CREATE TABLE IF NOT EXISTS manacommunity.education_document_signatures (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    document_id BIGINT NOT NULL,
    signer_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    signer_role VARCHAR(20) NOT NULL,
    signer_name VARCHAR(160) NOT NULL,
    method VARCHAR(12) NOT NULL DEFAULT 'ACCOUNT_ACK' CHECK (method IN ('ACCOUNT_ACK')),
    signature_hash CHAR(64) NOT NULL,
    signed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_doc_sig UNIQUE (document_id, signer_user_id),
    CONSTRAINT fk_edu_doc_sig_doc FOREIGN KEY (document_id, institution_id, community_id)
        REFERENCES manacommunity.education_generated_documents(id, institution_id, community_id) ON DELETE CASCADE
);

-- Expiry tracking for documents uploaded against a student record.
ALTER TABLE manacommunity.education_student_documents
    ADD COLUMN IF NOT EXISTS expires_on DATE,
    ADD COLUMN IF NOT EXISTS expiry_notified_at TIMESTAMPTZ;
CREATE INDEX IF NOT EXISTS idx_edu_student_doc_expiry ON manacommunity.education_student_documents (institution_id, community_id, expires_on) WHERE expires_on IS NOT NULL;

DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['education_document_templates', 'education_generated_documents', 'education_document_signatures'] LOOP
        EXECUTE format('ALTER TABLE manacommunity.%I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.%I', tbl);
        EXECUTE format(
            'CREATE POLICY tenant_community_isolation_policy ON manacommunity.%I '
            || 'USING (community_id = manacommunity.current_tenant_community_id()) '
            || 'WITH CHECK (community_id = manacommunity.current_tenant_community_id())',
            tbl);
    END LOOP;
END $$;

-- Public verification looks a document up by its unguessable token without a tenant context, returning only minimal fields.
CREATE OR REPLACE FUNCTION manacommunity.education_verify_document(p_token TEXT)
RETURNS TABLE (doc_number VARCHAR, title VARCHAR, doc_type VARCHAR, status VARCHAR, issued_on DATE, expires_on DATE,
               institution_name VARCHAR, holder_name TEXT, content_hash CHAR, signatures BIGINT)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = manacommunity, pg_catalog AS $$
    SELECT d.doc_number, d.title, d.doc_type, d.status, d.issued_on, d.expires_on, i.name,
           CASE WHEN d.subject_type = 'STUDENT'
                THEN (SELECT s.given_name || ' ' || COALESCE(LEFT(s.family_name, 1) || '.', '') FROM manacommunity.education_students s WHERE s.id = d.student_id)
                ELSE (SELECT split_part(COALESCE(u.full_name, 'Staff'), ' ', 1) FROM manacommunity.app_user u WHERE u.id = d.staff_user_id) END,
           d.content_hash,
           (SELECT COUNT(*) FROM manacommunity.education_document_signatures sg WHERE sg.document_id = d.id)
    FROM manacommunity.education_generated_documents d
    JOIN manacommunity.education_institutions i ON i.id = d.institution_id AND i.community_id = d.community_id
    WHERE d.verification_token = p_token
$$;
GRANT EXECUTE ON FUNCTION manacommunity.education_verify_document(TEXT) TO PUBLIC;
