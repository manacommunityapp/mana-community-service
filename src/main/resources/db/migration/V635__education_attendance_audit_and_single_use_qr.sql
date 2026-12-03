-- Production Hardening:
-- 1. Attendance Correction Audit History (education_attendance_audit)
-- 2. Single-Use Timed Bus Boarding QR Token Replay Lock (uq_edu_transport_boarding_qr_hash)

CREATE TABLE IF NOT EXISTS manacommunity.education_attendance_audit (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    attendance_record_id BIGINT NOT NULL REFERENCES manacommunity.education_attendance_records(id) ON DELETE CASCADE,
    student_id BIGINT NOT NULL,
    timetable_entry_id BIGINT,
    attendance_date DATE NOT NULL,
    previous_status VARCHAR(16) NOT NULL,
    new_status VARCHAR(16) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    corrected_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    corrected_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_att_audit_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_att_audit_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_edu_att_audit_student
    ON manacommunity.education_attendance_audit (institution_id, community_id, student_id, corrected_at DESC);

ALTER TABLE manacommunity.education_attendance_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_attendance_audit FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.education_attendance_audit;
CREATE POLICY tenant_community_isolation_policy ON manacommunity.education_attendance_audit
    USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());

-- Enforce one-time consumption of scanned timed Bus Boarding QR tokens
CREATE UNIQUE INDEX IF NOT EXISTS uq_edu_transport_boarding_qr_hash
    ON manacommunity.education_transport_boarding_logs (qr_token_hash)
    WHERE qr_token_hash IS NOT NULL;
