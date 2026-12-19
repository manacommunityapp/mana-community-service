-- Education P0 gap 4: attendance correction request -> approver -> applied change (with the existing audit row).

CREATE TABLE IF NOT EXISTS manacommunity.education_attendance_correction_requests (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    attendance_record_id BIGINT NOT NULL REFERENCES manacommunity.education_attendance_records(id) ON DELETE CASCADE,
    student_id BIGINT NOT NULL,
    timetable_entry_id BIGINT,
    attendance_date DATE NOT NULL,
    current_status VARCHAR(16) NOT NULL,
    requested_status VARCHAR(16) NOT NULL CHECK (requested_status IN ('PRESENT','ABSENT','LATE','EXCUSED')),
    reason VARCHAR(500) NOT NULL,
    requested_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    status VARCHAR(12) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED')),
    decided_by BIGINT REFERENCES manacommunity.app_user(id),
    decided_at TIMESTAMPTZ,
    decision_note VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_att_corr_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_att_corr_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);

-- Only one open request per attendance record.
CREATE UNIQUE INDEX IF NOT EXISTS uq_edu_att_corr_one_pending
    ON manacommunity.education_attendance_correction_requests (attendance_record_id) WHERE status = 'PENDING';
CREATE INDEX IF NOT EXISTS idx_edu_att_corr_inbox
    ON manacommunity.education_attendance_correction_requests (institution_id, community_id, status, created_at DESC);

ALTER TABLE manacommunity.education_attendance_correction_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_attendance_correction_requests FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.education_attendance_correction_requests;
CREATE POLICY tenant_community_isolation_policy ON manacommunity.education_attendance_correction_requests
    USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());
