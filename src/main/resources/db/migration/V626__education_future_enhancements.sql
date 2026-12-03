-- Future Enhancements Closure: Recurring Hostel/Mess/Transport Billing, Overdue Dunning Rules,
-- Substitute-Teacher Swaps, Alumni Mentorship & Endowments, and Granular Minor-Safety / Pickup Delegate Controls.

-- 1. Automated Recurring Hostel / Mess / Transport Billing Plans & Idempotent Period Runs
CREATE TABLE IF NOT EXISTS manacommunity.education_recurring_billing_plans (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT,
    charge_type VARCHAR(20) NOT NULL CHECK (charge_type IN ('HOSTEL','MESS','TRANSPORT')),
    name VARCHAR(160) NOT NULL,
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    currency VARCHAR(10) NOT NULL DEFAULT 'INR',
    billing_cycle VARCHAR(20) NOT NULL DEFAULT 'MONTHLY' CHECK (billing_cycle IN ('MONTHLY','TERM','QUARTERLY')),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_rbp_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id),
    UNIQUE (id, institution_id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_recurring_billing_runs (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    plan_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    billing_period VARCHAR(30) NOT NULL,
    fee_invoice_id BIGINT REFERENCES manacommunity.education_fee_invoices(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_rbr_plan FOREIGN KEY (plan_id, institution_id, community_id)
        REFERENCES manacommunity.education_recurring_billing_plans(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_rbr_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    UNIQUE (plan_id, student_id, billing_period)
);

-- 2. Overdue-Fee Dunning Rules & Execution Logs
CREATE TABLE IF NOT EXISTS manacommunity.education_fee_dunning_rules (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    name VARCHAR(160) NOT NULL,
    grace_days INTEGER NOT NULL DEFAULT 7 CHECK (grace_days >= 0),
    late_fee_flat NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (late_fee_flat >= 0),
    late_fee_percent NUMERIC(5,2) NOT NULL DEFAULT 0 CHECK (late_fee_percent >= 0 AND late_fee_percent <= 100),
    reminder_frequency_days INTEGER NOT NULL DEFAULT 7 CHECK (reminder_frequency_days >= 1),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_dr_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id),
    UNIQUE (id, institution_id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_fee_dunning_logs (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    rule_id BIGINT NOT NULL,
    fee_invoice_id BIGINT NOT NULL REFERENCES manacommunity.education_fee_invoices(id) ON DELETE CASCADE,
    late_fee_applied NUMERIC(12,2) NOT NULL DEFAULT 0,
    sent_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_dl_rule FOREIGN KEY (rule_id, institution_id, community_id)
        REFERENCES manacommunity.education_fee_dunning_rules(id, institution_id, community_id) ON DELETE CASCADE
);

-- 3. Substitute-Teacher Swap Assignments
CREATE TABLE IF NOT EXISTS manacommunity.education_teacher_substitutions (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    leave_request_id BIGINT REFERENCES manacommunity.education_leave_requests(id) ON DELETE SET NULL,
    timetable_entry_id BIGINT NOT NULL REFERENCES manacommunity.education_timetable_entries(id) ON DELETE CASCADE,
    substitution_date DATE NOT NULL,
    absent_teacher_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    substitute_teacher_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    status VARCHAR(20) NOT NULL DEFAULT 'ASSIGNED' CHECK (status IN ('ASSIGNED','ACCEPTED','COMPLETED','CANCELLED')),
    notes VARCHAR(500),
    assigned_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_sub_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id),
    UNIQUE (timetable_entry_id, substitution_date)
);

-- 4. Alumni Mentorship Scheduling & Endowments
CREATE TABLE IF NOT EXISTS manacommunity.education_alumni_mentorships (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    mentor_alumni_id BIGINT NOT NULL REFERENCES manacommunity.education_alumni_profiles(id) ON DELETE CASCADE,
    mentee_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    student_id BIGINT,
    topic VARCHAR(200) NOT NULL,
    scheduled_at TIMESTAMPTZ NOT NULL,
    duration_minutes INTEGER NOT NULL DEFAULT 30 CHECK (duration_minutes > 0 AND duration_minutes <= 240),
    meeting_link VARCHAR(500),
    notes VARCHAR(800),
    status VARCHAR(20) NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED','CONFIRMED','COMPLETED','CANCELLED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_am_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_endowment_campaigns (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(1200) NOT NULL,
    goal_amount NUMERIC(14,2) NOT NULL CHECK (goal_amount > 0),
    raised_amount NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (raised_amount >= 0),
    currency VARCHAR(10) NOT NULL DEFAULT 'INR',
    closes_on DATE,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','CLOSED')),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_ec_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id),
    UNIQUE (id, institution_id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_endowment_pledges (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    campaign_id BIGINT NOT NULL,
    donor_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    donor_community_id BIGINT NOT NULL REFERENCES manacommunity.community(id),
    donor_name VARCHAR(160) NOT NULL,
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    message VARCHAR(500),
    status VARCHAR(20) NOT NULL DEFAULT 'PLEDGED' CHECK (status IN ('PLEDGED','FULFILLED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_ep_camp FOREIGN KEY (campaign_id, institution_id, community_id)
        REFERENCES manacommunity.education_endowment_campaigns(id, institution_id, community_id) ON DELETE CASCADE
);

-- 5. Granular Minor-Safety & Pickup Delegate Controls
CREATE TABLE IF NOT EXISTS manacommunity.education_student_safety_controls (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    directory_visible BOOLEAN NOT NULL DEFAULT FALSE,
    photo_release_consent BOOLEAN NOT NULL DEFAULT FALSE,
    live_transport_tracking_shared BOOLEAN NOT NULL DEFAULT TRUE,
    require_pickup_otp BOOLEAN NOT NULL DEFAULT TRUE,
    emergency_medical_share BOOLEAN NOT NULL DEFAULT TRUE,
    updated_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_ssc_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    UNIQUE (institution_id, student_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_pickup_delegates (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    authorized_by_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    delegate_name VARCHAR(160) NOT NULL,
    phone VARCHAR(40) NOT NULL,
    relationship VARCHAR(80) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    expires_on DATE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_pd_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);

-- Enable fail-closed RLS across all V626 tables
DO $$
DECLARE
    t TEXT;
BEGIN
    FOREACH t IN ARRAY ARRAY[
        'education_recurring_billing_plans',
        'education_recurring_billing_runs',
        'education_fee_dunning_rules',
        'education_fee_dunning_logs',
        'education_teacher_substitutions',
        'education_alumni_mentorships',
        'education_endowment_campaigns',
        'education_endowment_pledges',
        'education_student_safety_controls',
        'education_pickup_delegates'
    ]
    LOOP
        EXECUTE format('ALTER TABLE manacommunity.%I ENABLE ROW LEVEL SECURITY;', t);
        EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY;', t);
        EXECUTE format('DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.%I;', t);
        EXECUTE format(
            'CREATE POLICY tenant_community_isolation_policy ON manacommunity.%I ' ||
            'USING (community_id = manacommunity.current_tenant_community_id()) ' ||
            'WITH CHECK (community_id = manacommunity.current_tenant_community_id());',
            t
        );
    END LOOP;
END $$;

-- Cross-community read policy for active endowment campaigns of verified institutions + donor pledges
DROP POLICY IF EXISTS education_public_endowments_read ON manacommunity.education_endowment_campaigns;
CREATE POLICY education_public_endowments_read ON manacommunity.education_endowment_campaigns
    FOR SELECT
    USING (
        status = 'ACTIVE'
        AND manacommunity.education_verified_institution_status(institution_id) = 'VERIFIED'
    );

DROP POLICY IF EXISTS education_pledge_donor_access ON manacommunity.education_endowment_pledges;
CREATE POLICY education_pledge_donor_access ON manacommunity.education_endowment_pledges
    FOR ALL
    USING (donor_community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (donor_community_id = manacommunity.current_tenant_community_id());
