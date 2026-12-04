-- Post-P2 Education ERP Enhancements:
-- 1. Exam Seating Allocation (education_exam_seating_allocations)
-- 2. Cross-Community Moderation & Abuse Reporting (education_moderation_reports)
-- 3. Expand Recurring Billing Plans to support CANTEEN monthly billing
-- 4. Horizontal Mana Commerce (commerce_product_id) & Mana SchoolBus (schoolbus_route_id) bridges

-- 1. Exam Seating Allocations
CREATE TABLE IF NOT EXISTS manacommunity.education_exam_seating_allocations (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    examination_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    room_number VARCHAR(60) NOT NULL,
    seat_number VARCHAR(30) NOT NULL,
    roll_label VARCHAR(60),
    assigned_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_seat_exam FOREIGN KEY (examination_id, institution_id, community_id)
        REFERENCES manacommunity.education_examinations(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_seat_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    UNIQUE (examination_id, student_id),
    UNIQUE (examination_id, room_number, seat_number)
);
CREATE INDEX IF NOT EXISTS idx_edu_seat_exam_room ON manacommunity.education_exam_seating_allocations
    (institution_id, community_id, examination_id, room_number, seat_number);

-- 2. Cross-Community Moderation & Abuse Reporting
CREATE TABLE IF NOT EXISTS manacommunity.education_moderation_reports (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    reporter_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    reporter_community_id BIGINT NOT NULL REFERENCES manacommunity.community(id),
    target_type VARCHAR(40) NOT NULL
        CHECK (target_type IN ('NETWORK_POST', 'MARKETPLACE_LISTING', 'ALUMNI_PROFILE', 'TUTOR_PROFILE')),
    target_id BIGINT NOT NULL,
    reason TEXT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN'
        CHECK (status IN ('OPEN', 'UNDER_REVIEW', 'RESOLVED', 'DISMISSED')),
    resolution_note TEXT,
    reviewed_by BIGINT REFERENCES manacommunity.app_user(id),
    reviewed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_mod_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_mod_inst_status ON manacommunity.education_moderation_reports
    (institution_id, community_id, status, created_at DESC);

-- 3. Expand Recurring Billing Plans charge_type to allow CANTEEN
DO $$
DECLARE
    cname TEXT;
BEGIN
    SELECT c.conname INTO cname
    FROM pg_constraint c
    WHERE c.conrelid = 'manacommunity.education_recurring_billing_plans'::regclass
      AND c.contype = 'c'
      AND pg_get_constraintdef(c.oid) ILIKE '%charge_type%'
    LIMIT 1;
    IF cname IS NOT NULL THEN
        EXECUTE format('ALTER TABLE manacommunity.education_recurring_billing_plans DROP CONSTRAINT %I', cname);
    END IF;
END $$;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_edu_rbp_charge_type'
          AND conrelid = 'manacommunity.education_recurring_billing_plans'::regclass
    ) THEN
        ALTER TABLE manacommunity.education_recurring_billing_plans
            ADD CONSTRAINT chk_edu_rbp_charge_type
            CHECK (charge_type IN ('HOSTEL', 'MESS', 'TRANSPORT', 'CANTEEN'));
    END IF;
END $$;

-- 4. Horizontal Mana Commerce & Mana SchoolBus Bridges
ALTER TABLE manacommunity.education_marketplace_listings
    ADD COLUMN IF NOT EXISTS commerce_product_id BIGINT;

ALTER TABLE manacommunity.education_transport_routes
    ADD COLUMN IF NOT EXISTS schoolbus_route_id BIGINT;

-- 5. Fail-Closed RLS for New V632 Tables
ALTER TABLE manacommunity.education_exam_seating_allocations ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_exam_seating_allocations FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.education_exam_seating_allocations;
CREATE POLICY tenant_community_isolation_policy ON manacommunity.education_exam_seating_allocations
    USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());

ALTER TABLE manacommunity.education_moderation_reports ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_moderation_reports FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS edu_moderation_select_policy ON manacommunity.education_moderation_reports;
DROP POLICY IF EXISTS edu_moderation_insert_policy ON manacommunity.education_moderation_reports;
DROP POLICY IF EXISTS edu_moderation_update_policy ON manacommunity.education_moderation_reports;
CREATE POLICY edu_moderation_select_policy ON manacommunity.education_moderation_reports
    FOR SELECT USING (
        community_id = manacommunity.current_tenant_community_id()
        OR reporter_community_id = manacommunity.current_tenant_community_id()
    );
CREATE POLICY edu_moderation_insert_policy ON manacommunity.education_moderation_reports
    FOR INSERT WITH CHECK (reporter_community_id = manacommunity.current_tenant_community_id());
CREATE POLICY edu_moderation_update_policy ON manacommunity.education_moderation_reports
    FOR UPDATE USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());
