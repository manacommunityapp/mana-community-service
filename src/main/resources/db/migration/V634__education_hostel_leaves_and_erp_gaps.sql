-- Formal School/College ERP Gap Closure:
-- 1. Hostel Leave / Out-Pass & Warden Gate Check-In/Check-Out (education_hostel_leaves)

CREATE TABLE IF NOT EXISTS manacommunity.education_hostel_leaves (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    allocation_id BIGINT NOT NULL REFERENCES manacommunity.education_hostel_allocations(id) ON DELETE CASCADE,
    student_id BIGINT NOT NULL,
    leave_type VARCHAR(24) NOT NULL DEFAULT 'OUTING'
        CHECK (leave_type IN ('OUTING', 'HOME_VISIT', 'MEDICAL', 'EMERGENCY')),
    reason VARCHAR(500) NOT NULL,
    destination VARCHAR(240),
    emergency_contact VARCHAR(60),
    starts_at TIMESTAMPTZ NOT NULL,
    expected_return_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CHECKED_OUT', 'RETURNED', 'CANCELLED')),
    requested_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    reviewed_by BIGINT REFERENCES manacommunity.app_user(id),
    reviewed_at TIMESTAMPTZ,
    review_note VARCHAR(300),
    checked_out_at TIMESTAMPTZ,
    returned_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_hostel_leave_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_hostel_leave_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_edu_hostel_leaves_inst_status
    ON manacommunity.education_hostel_leaves (institution_id, community_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_edu_hostel_leaves_student
    ON manacommunity.education_hostel_leaves (student_id, starts_at DESC);

ALTER TABLE manacommunity.education_hostel_leaves ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_hostel_leaves FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.education_hostel_leaves;
CREATE POLICY tenant_community_isolation_policy ON manacommunity.education_hostel_leaves
    USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());
