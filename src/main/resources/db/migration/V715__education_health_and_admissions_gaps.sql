-- Education P1 gaps (Vikku parity): nurse visits + health check-ups, admission tests/interviews,
-- admission document checklist and enquiry follow-up log.

CREATE TABLE IF NOT EXISTS manacommunity.education_nurse_visits (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    visit_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reason VARCHAR(300) NOT NULL,
    is_injury BOOLEAN NOT NULL DEFAULT FALSE,
    treatment VARCHAR(600),
    outcome VARCHAR(20) NOT NULL DEFAULT 'RETURNED_TO_CLASS'
        CHECK (outcome IN ('RETURNED_TO_CLASS','RESTED','PARENT_NOTIFIED','SENT_HOME','REFERRED')),
    parent_notified BOOLEAN NOT NULL DEFAULT FALSE,
    attended_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_nurse_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_nurse_student ON manacommunity.education_nurse_visits (institution_id, community_id, student_id, visit_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_health_checkups (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    checkup_date DATE NOT NULL,
    checkup_type VARCHAR(14) NOT NULL DEFAULT 'ANNUAL'
        CHECK (checkup_type IN ('ANNUAL','DENTAL','VISION','HEARING','VACCINATION','OTHER')),
    height_cm NUMERIC(5,1) CHECK (height_cm IS NULL OR height_cm > 0),
    weight_kg NUMERIC(5,1) CHECK (weight_kg IS NULL OR weight_kg > 0),
    findings VARCHAR(600),
    next_due_date DATE,
    recorded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_checkup_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_checkup_student ON manacommunity.education_health_checkups (institution_id, community_id, student_id, checkup_date DESC);
CREATE INDEX IF NOT EXISTS idx_edu_checkup_due ON manacommunity.education_health_checkups (institution_id, community_id, next_due_date) WHERE next_due_date IS NOT NULL;

CREATE TABLE IF NOT EXISTS manacommunity.education_admission_tests (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    enquiry_id BIGINT NOT NULL REFERENCES manacommunity.education_admission_enquiries(id) ON DELETE CASCADE,
    kind VARCHAR(14) NOT NULL CHECK (kind IN ('ENTRANCE_TEST','INTERVIEW')),
    scheduled_at TIMESTAMPTZ NOT NULL,
    venue VARCHAR(200),
    status VARCHAR(12) NOT NULL DEFAULT 'SCHEDULED' CHECK (status IN ('SCHEDULED','COMPLETED','NO_SHOW','CANCELLED')),
    score NUMERIC(6,2) CHECK (score IS NULL OR score >= 0),
    max_score NUMERIC(6,2) CHECK (max_score IS NULL OR max_score > 0),
    result VARCHAR(10) CHECK (result IS NULL OR result IN ('PASS','FAIL','WAITLIST')),
    notes VARCHAR(1000),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_edu_adm_test_score CHECK (score IS NULL OR max_score IS NULL OR score <= max_score),
    CONSTRAINT fk_edu_adm_test_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_adm_test_enquiry ON manacommunity.education_admission_tests (institution_id, community_id, enquiry_id, scheduled_at);
CREATE INDEX IF NOT EXISTS idx_edu_adm_test_upcoming ON manacommunity.education_admission_tests (institution_id, community_id, scheduled_at) WHERE status = 'SCHEDULED';

CREATE TABLE IF NOT EXISTS manacommunity.education_admission_documents (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    enquiry_id BIGINT NOT NULL REFERENCES manacommunity.education_admission_enquiries(id) ON DELETE CASCADE,
    doc_type VARCHAR(60) NOT NULL,
    status VARCHAR(10) NOT NULL DEFAULT 'REQUIRED' CHECK (status IN ('REQUIRED','RECEIVED','VERIFIED','REJECTED')),
    note VARCHAR(300),
    updated_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_adm_doc UNIQUE (enquiry_id, doc_type),
    CONSTRAINT fk_edu_adm_doc_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS manacommunity.education_admission_followups (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    enquiry_id BIGINT NOT NULL REFERENCES manacommunity.education_admission_enquiries(id) ON DELETE CASCADE,
    due_on DATE NOT NULL,
    note VARCHAR(500),
    completed_at TIMESTAMPTZ,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_adm_fu_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_adm_fu_due ON manacommunity.education_admission_followups (institution_id, community_id, due_on) WHERE completed_at IS NULL;

DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_nurse_visits', 'education_health_checkups', 'education_admission_tests',
        'education_admission_documents', 'education_admission_followups'
    ] LOOP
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
