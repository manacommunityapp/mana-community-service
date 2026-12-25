-- V777: Education ERP Enterprise & Multi-School SaaS Gaps
-- 1. Education Groups / School Chains / Trusts hierarchy
-- 2. Platform-level Education Module Catalog (3-tier module gating: Platform -> Plan -> Institution Override)
-- 3. White-label Institution Branding & Custom Domain Microsite Config
-- 4. Surveys & Feedback for Parents, Students, and Staff
-- 5. Holistic Progress Cards (NEP / Co-Scholastic Rubrics & Assessments)
-- 6. Undo & Recovery Centre (Soft-Delete Archive & Restore)
-- 7. Campus CCTV Stream Bridge

-- 1. Education Groups / Chains / Trusts
CREATE TABLE IF NOT EXISTS manacommunity.education_groups (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(180) NOT NULL,
    group_type VARCHAR(32) NOT NULL DEFAULT 'SCHOOL_CHAIN'
        CHECK (group_type IN ('SCHOOL_CHAIN', 'EDUCATIONAL_TRUST', 'UNIVERSITY_SYSTEM', 'FRANCHISE_NETWORK')),
    headquarters_city VARCHAR(120),
    contact_name VARCHAR(140),
    contact_email VARCHAR(180),
    contact_phone VARCHAR(40),
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED', 'ARCHIVED')),
    created_by BIGINT REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS manacommunity.education_group_members (
    id BIGSERIAL PRIMARY KEY,
    group_id BIGINT NOT NULL REFERENCES manacommunity.education_groups(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    role VARCHAR(32) NOT NULL DEFAULT 'GROUP_ADMIN'
        CHECK (role IN ('GROUP_OWNER', 'GROUP_ADMIN', 'GROUP_FINANCE', 'GROUP_AUDITOR')),
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INACTIVE')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (group_id, user_id)
);

ALTER TABLE manacommunity.education_institutions
    ADD COLUMN IF NOT EXISTS group_id BIGINT REFERENCES manacommunity.education_groups(id);

CREATE INDEX IF NOT EXISTS idx_edu_institutions_group_id ON manacommunity.education_institutions(group_id);

-- 2. Platform-level Education Module Catalog (Tier 1 of 3-tier gating)
CREATE TABLE IF NOT EXISTS manacommunity.education_platform_module_catalog (
    module_code VARCHAR(48) PRIMARY KEY,
    display_name VARCHAR(120) NOT NULL,
    category VARCHAR(48) NOT NULL,
    description TEXT,
    platform_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    default_tier VARCHAR(32) NOT NULL DEFAULT 'STANDARD',
    updated_by BIGINT REFERENCES manacommunity.app_user(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

INSERT INTO manacommunity.education_platform_module_catalog (module_code, display_name, category, description, platform_enabled, default_tier) VALUES
    ('ADMIN', 'Institution & Academic Setup', 'CORE', 'Institutions, branches, academic years, classes, sections, and calendar', TRUE, 'FREE_PILOT'),
    ('STUDENTS', 'Student Information System', 'CORE', 'Student profiles, guardians, ID cards, documents, transfers, and promotions', TRUE, 'FREE_PILOT'),
    ('ATTENDANCE', 'Student & Staff Attendance', 'CORE', 'Daily/period attendance, QR check-in, audit trail, and offline sync', TRUE, 'FREE_PILOT'),
    ('TIMETABLE', 'Timetable & Substitutions', 'CORE', 'Class and teacher timetables plus substitute teacher allocation', TRUE, 'FREE_PILOT'),
    ('FEES', 'Fees & Billing Ledger', 'FINANCE', 'Fee structures, installments, invoices, receipts, refunds, and dunning', TRUE, 'FREE_PILOT'),
    ('DASHBOARDS', 'Role Dashboards', 'CORE', 'Admin, Teacher, Parent, and Student summary dashboards', TRUE, 'FREE_PILOT'),
    ('NOTIFICATIONS', 'Notices & Inbox', 'COMMUNICATION', 'School notices, parent messages, and notification inbox', TRUE, 'FREE_PILOT'),
    ('DIARY', 'Digital Diary', 'COMMUNICATION', 'Daily classwork/homework notes with parent acknowledgements', TRUE, 'FREE_PILOT'),
    ('MICROSITE', 'Public School Microsite', 'GROWTH', 'Public institution profile, courses, events, and admission enquiry funnel', TRUE, 'FREE_PILOT'),
    ('BRANDING', 'White-Label Branding & Domains', 'GROWTH', 'Custom domain mapping, theme colors, logo, and school website builder', TRUE, 'STANDARD'),
    ('EXAMS', 'Examinations & Seating', 'ACADEMICS', 'Exam schedules, hall tickets, invigilators, auto-seating, and OMR evaluation', TRUE, 'STANDARD'),
    ('LMS', 'LMS & Virtual Classrooms', 'ACADEMICS', 'Lesson plans, homework, assignments, materials, quizzes, and live classes', TRUE, 'STANDARD'),
    ('OBE', 'Outcome-Based Education (OBE)', 'ACADEMICS', 'Course outcomes, program outcomes, CO-PO mapping, and attainment', TRUE, 'STANDARD'),
    ('REPORT_CARDS', 'Report Cards & Grading', 'ACADEMICS', 'Grading scales, report card generation, PDF export, and AI explanations', TRUE, 'STANDARD'),
    ('HOLISTIC_PROGRESS', 'Holistic Progress Cards', 'ACADEMICS', 'NEP co-scholastic rubrics and teacher/peer/self holistic assessments', TRUE, 'STANDARD'),
    ('CERTIFICATES', 'Digital Certificates', 'ACADEMICS', 'Tamper-evident certificates with public QR/token verification', TRUE, 'STANDARD'),
    ('LIBRARY', 'Library Management', 'CAMPUS', 'Book catalog, loans, returns, reservations, overdue tracking, and fines', TRUE, 'STANDARD'),
    ('LIBRARY_PLUS', 'Library Reservations & Fines', 'CAMPUS', 'Advanced library rules, reservation queues, and fine settlement', TRUE, 'STANDARD'),
    ('HOSTEL', 'Hostel & Room Allocation', 'CAMPUS', 'Hostel rooms, bed allocations, leave requests, and checkout/checkin', TRUE, 'STANDARD'),
    ('HOSTEL_PLUS', 'Hostel Roll Call & Mess', 'CAMPUS', 'Daily warden roll call and weekly hostel mess menus', TRUE, 'STANDARD'),
    ('TRANSPORT', 'School Transport & GPS', 'CAMPUS', 'Routes, vehicles, stops, student transport QR, and live location updates', TRUE, 'STANDARD'),
    ('TRANSPORT_PLUS', 'Fleet Maintenance & Fuel', 'CAMPUS', 'Vehicle maintenance schedules, fuel logs, and route overview', TRUE, 'STANDARD'),
    ('PARENT_GROUPS', 'Parent Communities', 'COMMUNICATION', 'Class and school parent discussion groups', TRUE, 'STANDARD'),
    ('SURVEYS', 'Surveys & Feedback', 'COMMUNICATION', 'Structured surveys and feedback collection for parents, students, and staff', TRUE, 'STANDARD'),
    ('EVENTS_BRIDGE', 'Campus Events & Ticketing', 'ECOSYSTEM', 'Bridge to shared Mana Events, ticket categories, and photo galleries', TRUE, 'STANDARD'),
    ('SPORTS_BRIDGE', 'Campus Sports Tournaments', 'ECOSYSTEM', 'Bridge to shared Mana Sports tournaments', TRUE, 'CAMPUS_PRO'),
    ('GALLERY', 'Campus Photo Gallery', 'ECOSYSTEM', 'Event albums and public microsite galleries', TRUE, 'STANDARD'),
    ('PAYROLL', 'Staff Compensation & Payroll', 'HR', 'Compensation templates, payroll runs, approvals, and PDF payslips', TRUE, 'CAMPUS_PRO'),
    ('HR_BRIDGE', 'Workforce HRM Bridge', 'HR', 'Staff provisioning, offboarding, appraisals, and public job vacancies', TRUE, 'CAMPUS_PRO'),
    ('RFID_DEVICES', 'Biometric & RFID Devices', 'CAMPUS', 'Gate/classroom attendance terminals and credential ingestion', TRUE, 'CAMPUS_PRO'),
    ('CCTV_BRIDGE', 'Campus CCTV Monitoring', 'CAMPUS', 'Link campus zones and classrooms to Mana CCTV streams', TRUE, 'CAMPUS_PRO'),
    ('ANALYTICS', 'Advanced Analytics & Trends', 'ANALYTICS', 'Institution KPIs, enrollment trends, and data export bundles', TRUE, 'CAMPUS_PRO'),
    ('MANA_BUDDY', 'Mana Education Buddy AI', 'AI', 'AI student learning assistant, draft MCQs, and lesson plan generator', TRUE, 'CAMPUS_PRO'),
    ('ALUMNI', 'Alumni Network & Endowments', 'CAREER', 'Alumni profiles, connections, mentorships, and endowment campaigns', TRUE, 'CAMPUS_PRO'),
    ('PLACEMENTS', 'Campus Placements', 'CAREER', 'Employers, job postings, student applications, and status tracking', TRUE, 'CAMPUS_PRO'),
    ('SPORTS_LEAGUES', 'Inter-School Sports Leagues', 'ECOSYSTEM', 'Leagues, matches, scores, and live standings across institutions', TRUE, 'CAMPUS_PRO'),
    ('MARKETPLACE', 'School Store & Uniforms', 'ECOSYSTEM', 'Institution marketplace listings, orders, and reviews', TRUE, 'CAMPUS_PRO'),
    ('SCHOLARSHIPS', 'Scholarships & Fee Awards', 'FINANCE', 'Scholarship programs, student applications, and concession reviews', TRUE, 'CAMPUS_PRO'),
    ('NETWORK', 'Inter-School Network', 'ECOSYSTEM', 'Cross-institution announcements, posts, tutors, and moderation', TRUE, 'CAMPUS_PRO'),
    ('DISCIPLINE', 'Discipline & Welfare Register', 'WELFARE', 'Incident tracking, parent sharing, follow-ups, and welfare summaries', TRUE, 'STANDARD'),
    ('PTM', 'Parent-Teacher Meetings', 'COMMUNICATION', 'Teacher slot publishing, parent booking, and completion notes', TRUE, 'STANDARD'),
    ('COMPLAINTS', 'Campus Complaints & Tickets', 'WELFARE', 'Parent/student grievance tickets, assignment, comments, and SLA escalation', TRUE, 'STANDARD'),
    ('REPORTS', 'Compliance & Report Center', 'ANALYTICS', 'Pre-built regulatory, academic, and financial reports with CSV/PDF export', TRUE, 'STANDARD'),
    ('ATTENDANCE_APPROVALS', 'Attendance Corrections', 'CORE', 'Teacher attendance correction requests and coordinator approval workflow', TRUE, 'STANDARD'),
    ('HEALTH', 'Student Health & Infirmary', 'WELFARE', 'Medical profiles, nurse visits, and periodic health check-ups', TRUE, 'STANDARD'),
    ('ADMISSIONS_PLUS', 'Admissions CRM Pipeline', 'GROWTH', 'Enquiry pipeline, entrance tests, merit lists, documents, and follow-ups', TRUE, 'STANDARD'),
    ('PROCUREMENT', 'Campus Vendors & Purchase Requests', 'OPERATIONS', 'Vendor directory and purchase request approval/receiving lifecycle', TRUE, 'CAMPUS_PRO'),
    ('ASSETS', 'Campus Asset Register', 'OPERATIONS', 'Fixed asset tracking and preventive maintenance logs', TRUE, 'CAMPUS_PRO'),
    ('HOUSES', 'School Houses & Points', 'WELFARE', 'House allocation, point categories, awards, and live leaderboards', TRUE, 'STANDARD'),
    ('DOCUMENTS_PLUS', 'Document Templates & Signatures', 'ADMINISTRATION', 'Custom letter/TC templates, digital signatures, integrity, and expiry tracking', TRUE, 'STANDARD'),
    ('RECOVERY_CENTRE', 'Undo & Recovery Centre', 'ADMINISTRATION', 'Soft-delete archive and one-click restore for critical education records', TRUE, 'STANDARD')
ON CONFLICT (module_code) DO NOTHING;

-- 3. White-label Institution Branding & Custom Domain Microsite Config
CREATE TABLE IF NOT EXISTS manacommunity.education_institution_branding (
    institution_id BIGINT PRIMARY KEY,
    community_id BIGINT NOT NULL,
    custom_domain VARCHAR(255) UNIQUE,
    domain_verified BOOLEAN NOT NULL DEFAULT FALSE,
    tagline VARCHAR(240),
    about_text TEXT,
    logo_url VARCHAR(500),
    banner_url VARCHAR(500),
    primary_color VARCHAR(24) NOT NULL DEFAULT '#047857',
    accent_color VARCHAR(24) NOT NULL DEFAULT '#0f172a',
    facilities_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    highlights_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    admissions_open BOOLEAN NOT NULL DEFAULT TRUE,
    admissions_cta_text VARCHAR(160) DEFAULT 'Apply for Admission',
    contact_email VARCHAR(180),
    contact_phone VARCHAR(40),
    address TEXT,
    social_links_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    updated_by BIGINT REFERENCES manacommunity.app_user(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_branding_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

-- 4. Surveys & Feedback
CREATE TABLE IF NOT EXISTS manacommunity.education_surveys (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    audience VARCHAR(24) NOT NULL DEFAULT 'ALL' CHECK (audience IN ('ALL', 'PARENTS', 'STUDENTS', 'STAFF')),
    questions_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    anonymous BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('DRAFT', 'OPEN', 'CLOSED')),
    closes_at TIMESTAMPTZ,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_survey_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_edu_survey_scope UNIQUE (id, institution_id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_survey_responses (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    survey_id BIGINT NOT NULL,
    respondent_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    respondent_role VARCHAR(32) NOT NULL DEFAULT 'PARENT',
    answers_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    rating INT CHECK (rating IS NULL OR (rating >= 1 AND rating <= 5)),
    comments TEXT,
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_survey_resp_survey FOREIGN KEY (survey_id, institution_id, community_id)
        REFERENCES manacommunity.education_surveys(id, institution_id, community_id) ON DELETE CASCADE,
    UNIQUE (survey_id, respondent_user_id)
);

-- 5. Holistic Progress Cards (NEP / Co-Scholastic)
CREATE TABLE IF NOT EXISTS manacommunity.education_holistic_rubrics (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    domain VARCHAR(48) NOT NULL CHECK (domain IN ('COGNITIVE', 'SOCIO_EMOTIONAL', 'PHYSICAL', 'ARTS_CREATIVE', 'ETHICS_CITIZENSHIP', 'LIFE_SKILLS')),
    competency_code VARCHAR(40) NOT NULL,
    title VARCHAR(180) NOT NULL,
    description TEXT,
    scale_levels_json JSONB NOT NULL DEFAULT '["BEGINNER","DEVELOPING","PROFICIENT","EXEMPLARY"]'::jsonb,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_rubric_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_edu_rubric_scope UNIQUE (id, institution_id, community_id),
    UNIQUE (institution_id, competency_code)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_holistic_assessments (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    rubric_id BIGINT NOT NULL,
    academic_year_id BIGINT,
    term_label VARCHAR(64) NOT NULL DEFAULT 'TERM_1',
    assessor_type VARCHAR(24) NOT NULL DEFAULT 'TEACHER' CHECK (assessor_type IN ('TEACHER', 'SELF', 'PEER', 'PARENT')),
    proficiency_level VARCHAR(32) NOT NULL,
    score_numeric NUMERIC(5,2),
    remarks TEXT,
    assessed_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    assessed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_holistic_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_holistic_rubric FOREIGN KEY (rubric_id, institution_id, community_id)
        REFERENCES manacommunity.education_holistic_rubrics(id, institution_id, community_id) ON DELETE CASCADE
);

-- 6. Undo & Recovery Centre
CREATE TABLE IF NOT EXISTS manacommunity.education_recovery_bin (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    entity_type VARCHAR(64) NOT NULL,
    entity_id VARCHAR(64) NOT NULL,
    display_label VARCHAR(200) NOT NULL,
    reason VARCHAR(400),
    snapshot_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(24) NOT NULL DEFAULT 'ARCHIVED' CHECK (status IN ('ARCHIVED', 'RESTORED', 'PURGED')),
    deleted_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    deleted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    restored_by BIGINT REFERENCES manacommunity.app_user(id),
    restored_at TIMESTAMPTZ,
    CONSTRAINT fk_edu_recovery_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_edu_recovery_inst_status ON manacommunity.education_recovery_bin(institution_id, community_id, status, deleted_at DESC);

-- 7. Campus CCTV Bridge
CREATE TABLE IF NOT EXISTS manacommunity.education_cctv_links (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT,
    camera_code VARCHAR(80) NOT NULL,
    zone_label VARCHAR(160) NOT NULL,
    stream_path VARCHAR(300),
    access_level VARCHAR(24) NOT NULL DEFAULT 'ADMIN_ONLY' CHECK (access_level IN ('ADMIN_ONLY', 'STAFF', 'GUARDIAN_LIMITED')),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_cctv_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

-- Fail-closed tenant RLS on all institution-scoped V777 tables
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_institution_branding',
        'education_surveys',
        'education_survey_responses',
        'education_holistic_rubrics',
        'education_holistic_assessments',
        'education_recovery_bin',
        'education_cctv_links'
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
