-- Education P0 gap 1: Discipline & behaviour register (Vikku "Discipline" module parity).
--   education_discipline_incidents  - one row per reported incident for a student
--   education_discipline_followups  - counselling / parent meeting / warning / suspension actions raised against an incident

CREATE TABLE IF NOT EXISTS manacommunity.education_discipline_incidents (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    reported_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    incident_date DATE NOT NULL DEFAULT CURRENT_DATE,
    category VARCHAR(40) NOT NULL DEFAULT 'GENERAL',
    severity VARCHAR(12) NOT NULL DEFAULT 'MINOR' CHECK (severity IN ('MINOR','MAJOR','CRITICAL')),
    title VARCHAR(180) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    action_taken VARCHAR(1000),
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','UNDER_REVIEW','ACTION_TAKEN','CLOSED')),
    parent_visible BOOLEAN NOT NULL DEFAULT FALSE,
    closed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_disc_inc_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_disc_inc_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_edu_disc_inc_scope UNIQUE (id, institution_id, community_id)
);

CREATE INDEX IF NOT EXISTS idx_edu_disc_inc_student
    ON manacommunity.education_discipline_incidents (institution_id, community_id, student_id, incident_date DESC);
CREATE INDEX IF NOT EXISTS idx_edu_disc_inc_status
    ON manacommunity.education_discipline_incidents (institution_id, community_id, status, incident_date DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_discipline_followups (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    incident_id BIGINT NOT NULL,
    followup_type VARCHAR(20) NOT NULL
        CHECK (followup_type IN ('COUNSELLING','PARENT_MEETING','WARNING','DETENTION','SUSPENSION','OTHER')),
    due_date DATE,
    completed_at TIMESTAMPTZ,
    notes VARCHAR(1000),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_disc_fu_incident FOREIGN KEY (incident_id, institution_id, community_id)
        REFERENCES manacommunity.education_discipline_incidents(id, institution_id, community_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_edu_disc_fu_incident
    ON manacommunity.education_discipline_followups (institution_id, community_id, incident_id);

DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['education_discipline_incidents', 'education_discipline_followups'] LOOP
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
