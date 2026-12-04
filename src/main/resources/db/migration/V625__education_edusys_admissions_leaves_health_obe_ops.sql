-- EduSys & Mana spec gap closure: Admissions CRM & Merit Lists, Pre-school logs, Medical records,
-- Staff/Student Leaves & Staff Attendance, Transport stops & Pickup OTPs, OBE & Re-evaluation/Hall Tickets,
-- Support tickets, Tutor discovery, and Marketplace reviews with fail-closed tenant RLS.

-- 1. Admissions CRM & Merit Lists
CREATE TABLE IF NOT EXISTS manacommunity.education_admission_enquiries (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    academic_year_id BIGINT,
    enquiry_code VARCHAR(40) NOT NULL,
    applicant_name VARCHAR(160) NOT NULL,
    guardian_name VARCHAR(160),
    phone VARCHAR(40),
    email VARCHAR(180),
    target_class_name VARCHAR(80),
    source VARCHAR(40) NOT NULL DEFAULT 'DIRECT',
    status VARCHAR(20) NOT NULL DEFAULT 'NEW' CHECK (status IN ('NEW','CONTACTED','APPLIED','SHORTLISTED','ADMITTED','CLOSED')),
    follow_up_on DATE,
    notes VARCHAR(1000),
    converted_student_id BIGINT,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_enq_inst FOREIGN KEY (institution_id,community_id)
        REFERENCES manacommunity.education_institutions(id,community_id),
    CONSTRAINT fk_education_enq_branch FOREIGN KEY (branch_id,institution_id,community_id)
        REFERENCES manacommunity.education_branches(id,institution_id,community_id),
    UNIQUE (institution_id, enquiry_code)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_merit_lists (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    class_id BIGINT,
    title VARCHAR(180) NOT NULL,
    cutoff_score NUMERIC(8,2) NOT NULL DEFAULT 0,
    published BOOLEAN NOT NULL DEFAULT FALSE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_ml_inst FOREIGN KEY (institution_id,community_id)
        REFERENCES manacommunity.education_institutions(id,community_id),
    UNIQUE (id, institution_id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_merit_list_entries (
    id BIGSERIAL PRIMARY KEY,
    merit_list_id BIGINT NOT NULL,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    enquiry_id BIGINT REFERENCES manacommunity.education_admission_enquiries(id) ON DELETE SET NULL,
    applicant_name VARCHAR(160) NOT NULL,
    rank_number INTEGER NOT NULL CHECK (rank_number > 0),
    score NUMERIC(8,2) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'SELECTED' CHECK (status IN ('SELECTED','WAITLISTED','ADMITTED','DECLINED')),
    CONSTRAINT fk_education_mle_list FOREIGN KEY (merit_list_id,institution_id,community_id)
        REFERENCES manacommunity.education_merit_lists(id,institution_id,community_id) ON DELETE CASCADE
);

-- 2. Pre-School Daily Activity / Meal / Nap Logs
CREATE TABLE IF NOT EXISTS manacommunity.education_preschool_logs (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    log_date DATE NOT NULL DEFAULT CURRENT_DATE,
    meal_status VARCHAR(80),
    nap_minutes INTEGER CHECK (nap_minutes IS NULL OR nap_minutes >= 0),
    mood VARCHAR(40),
    activities VARCHAR(600),
    notes VARCHAR(600),
    recorded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_pre_student FOREIGN KEY (student_id,institution_id,community_id)
        REFERENCES manacommunity.education_students(id,institution_id,community_id) ON DELETE CASCADE,
    UNIQUE (student_id, log_date)
);

-- 3. Student Healthcare / Medical Records
CREATE TABLE IF NOT EXISTS manacommunity.education_student_medical_records (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    blood_group VARCHAR(16),
    allergies VARCHAR(600),
    conditions VARCHAR(600),
    vaccinations VARCHAR(800),
    emergency_notes VARCHAR(600),
    doctor_name VARCHAR(160),
    updated_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_med_student FOREIGN KEY (student_id,institution_id,community_id)
        REFERENCES manacommunity.education_students(id,institution_id,community_id) ON DELETE CASCADE,
    UNIQUE (institution_id, student_id)
);

-- 4. Leave Management & Staff Daily Attendance
CREATE TABLE IF NOT EXISTS manacommunity.education_leave_requests (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    applicant_type VARCHAR(16) NOT NULL CHECK (applicant_type IN ('STUDENT','STAFF')),
    student_id BIGINT,
    user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    starts_on DATE NOT NULL,
    ends_on DATE NOT NULL,
    reason VARCHAR(600) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED')),
    reviewed_by BIGINT REFERENCES manacommunity.app_user(id),
    reviewed_at TIMESTAMPTZ,
    review_note VARCHAR(400),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (ends_on >= starts_on),
    CONSTRAINT fk_education_leave_inst FOREIGN KEY (institution_id,community_id)
        REFERENCES manacommunity.education_institutions(id,community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_staff_attendance (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT,
    user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    attendance_date DATE NOT NULL DEFAULT CURRENT_DATE,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PRESENT','ABSENT','LATE','HALF_DAY','ON_LEAVE')),
    note VARCHAR(300),
    recorded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_staff_att_inst FOREIGN KEY (institution_id,community_id)
        REFERENCES manacommunity.education_institutions(id,community_id),
    UNIQUE (institution_id, user_id, attendance_date)
);

-- 5. Transport Stops & Authorized Guardian Pickup OTPs
CREATE TABLE IF NOT EXISTS manacommunity.education_transport_stops (
    id BIGSERIAL PRIMARY KEY,
    route_id BIGINT NOT NULL REFERENCES manacommunity.education_transport_routes(id) ON DELETE CASCADE,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    stop_order INTEGER NOT NULL CHECK (stop_order > 0),
    stop_name VARCHAR(160) NOT NULL,
    pickup_time VARCHAR(20),
    drop_time VARCHAR(20),
    monthly_fee NUMERIC(10,2) NOT NULL DEFAULT 0 CHECK (monthly_fee >= 0),
    UNIQUE (route_id, stop_order)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_pickup_verifications (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    guardian_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    otp_hash VARCHAR(128) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    verified_at TIMESTAMPTZ,
    verified_by BIGINT REFERENCES manacommunity.app_user(id),
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','VERIFIED','EXPIRED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_pickup_student FOREIGN KEY (student_id,institution_id,community_id)
        REFERENCES manacommunity.education_students(id,institution_id,community_id) ON DELETE CASCADE
);

-- 6. Higher-Ed OBE (CO-PO) & Exam Hall Tickets / Re-evaluation / Moderation
CREATE TABLE IF NOT EXISTS manacommunity.education_course_outcomes (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    code VARCHAR(32) NOT NULL,
    description VARCHAR(600) NOT NULL,
    bloom_level VARCHAR(40) NOT NULL DEFAULT 'UNDERSTAND',
    CONSTRAINT fk_education_co_course FOREIGN KEY (course_id,institution_id,community_id)
        REFERENCES manacommunity.education_courses(id,institution_id,community_id) ON DELETE CASCADE,
    UNIQUE (course_id, code)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_program_outcomes (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    department_id BIGINT,
    code VARCHAR(32) NOT NULL,
    description VARCHAR(600) NOT NULL,
    CONSTRAINT fk_education_po_inst FOREIGN KEY (institution_id,community_id)
        REFERENCES manacommunity.education_institutions(id,community_id),
    UNIQUE (institution_id, code)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_co_po_mappings (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    course_outcome_id BIGINT NOT NULL REFERENCES manacommunity.education_course_outcomes(id) ON DELETE CASCADE,
    program_outcome_id BIGINT NOT NULL REFERENCES manacommunity.education_program_outcomes(id) ON DELETE CASCADE,
    correlation_level SMALLINT NOT NULL CHECK (correlation_level BETWEEN 1 AND 3),
    UNIQUE (course_outcome_id, program_outcome_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_exam_hall_tickets (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    examination_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    hall_number VARCHAR(40) NOT NULL,
    seat_number VARCHAR(40) NOT NULL,
    ticket_code VARCHAR(80) NOT NULL UNIQUE,
    issued_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_ht_exam FOREIGN KEY (examination_id,institution_id,community_id)
        REFERENCES manacommunity.education_examinations(id,institution_id,community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_ht_student FOREIGN KEY (student_id,institution_id,community_id)
        REFERENCES manacommunity.education_students(id,institution_id,community_id) ON DELETE CASCADE,
    UNIQUE (examination_id, student_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_exam_reevaluations (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    mark_id BIGINT NOT NULL REFERENCES manacommunity.education_exam_marks(id) ON DELETE CASCADE,
    examination_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    request_type VARCHAR(20) NOT NULL CHECK (request_type IN ('REVALUATION','SUPPLEMENTARY','MODERATION')),
    reason VARCHAR(600) NOT NULL,
    original_score NUMERIC(8,2) NOT NULL,
    updated_score NUMERIC(8,2),
    status VARCHAR(20) NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED','APPROVED','COMPLETED','REJECTED')),
    requested_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    reviewed_by BIGINT REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 7. Support Tickets, Tutor Discovery & Marketplace Reviews
CREATE TABLE IF NOT EXISTS manacommunity.education_support_tickets (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    requester_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    category VARCHAR(40) NOT NULL DEFAULT 'GENERAL',
    subject VARCHAR(180) NOT NULL,
    description VARCHAR(1500) NOT NULL,
    priority VARCHAR(16) NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW','MEDIUM','HIGH')),
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','IN_PROGRESS','RESOLVED','CLOSED')),
    resolution_note VARCHAR(600),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_ticket_inst FOREIGN KEY (institution_id,community_id)
        REFERENCES manacommunity.education_institutions(id,community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_tutor_profiles (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    display_name VARCHAR(160) NOT NULL,
    subjects VARCHAR(300) NOT NULL,
    mode VARCHAR(20) NOT NULL DEFAULT 'HYBRID' CHECK (mode IN ('ONLINE','IN_PERSON','HYBRID')),
    hourly_rate NUMERIC(10,2) NOT NULL DEFAULT 0 CHECK (hourly_rate >= 0),
    city VARCHAR(100),
    bio VARCHAR(800),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_tutor_inst FOREIGN KEY (institution_id,community_id)
        REFERENCES manacommunity.education_institutions(id,community_id),
    UNIQUE (institution_id, user_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_marketplace_reviews (
    id BIGSERIAL PRIMARY KEY,
    listing_id BIGINT NOT NULL REFERENCES manacommunity.education_marketplace_listings(id) ON DELETE CASCADE,
    reviewer_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    reviewer_community_id BIGINT NOT NULL,
    rating SMALLINT NOT NULL CHECK (rating BETWEEN 1 AND 5),
    review_text VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (listing_id, reviewer_user_id)
);

-- Fail-closed tenant isolation RLS for all V625 tables
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_admission_enquiries', 'education_merit_lists', 'education_merit_list_entries',
        'education_preschool_logs', 'education_student_medical_records', 'education_leave_requests',
        'education_staff_attendance', 'education_transport_stops', 'education_pickup_verifications',
        'education_course_outcomes', 'education_program_outcomes', 'education_co_po_mappings',
        'education_exam_hall_tickets', 'education_exam_reevaluations', 'education_support_tickets'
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

ALTER TABLE manacommunity.education_tutor_profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_tutor_profiles FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS education_tutor_profiles_select_policy ON manacommunity.education_tutor_profiles;
DROP POLICY IF EXISTS education_tutor_profiles_write_policy ON manacommunity.education_tutor_profiles;
CREATE POLICY education_tutor_profiles_select_policy ON manacommunity.education_tutor_profiles
    FOR SELECT USING (
        community_id = manacommunity.current_tenant_community_id()
        OR (active = TRUE AND manacommunity.education_verified_institution_status(institution_id) = 'VERIFIED')
    );
CREATE POLICY education_tutor_profiles_write_policy ON manacommunity.education_tutor_profiles
    FOR ALL USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());

ALTER TABLE manacommunity.education_marketplace_reviews ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_marketplace_reviews FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS education_mkt_reviews_policy ON manacommunity.education_marketplace_reviews;
CREATE POLICY education_mkt_reviews_policy ON manacommunity.education_marketplace_reviews
    FOR ALL USING (
        reviewer_community_id = manacommunity.current_tenant_community_id()
        OR EXISTS (SELECT 1 FROM manacommunity.education_marketplace_listings l WHERE l.id = listing_id AND l.status = 'ACTIVE')
    )
    WITH CHECK (reviewer_community_id = manacommunity.current_tenant_community_id());
