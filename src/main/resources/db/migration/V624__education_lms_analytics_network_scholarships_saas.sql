-- Complete P1/P2 Education ERP schema: LMS materials/quizzes, sports divisions, scholarship programs, inter-community network feed, and SaaS subscriptions.

-- 1. LMS Study Materials & Quizzes
CREATE TABLE IF NOT EXISTS manacommunity.education_learning_materials (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    lesson_plan_id BIGINT,
    material_type VARCHAR(20) NOT NULL CHECK (material_type IN ('NOTE','LINK','VIDEO_LINK','SLIDES','DOCUMENT')),
    title VARCHAR(200) NOT NULL,
    summary TEXT,
    resource_url VARCHAR(1000),
    media_id UUID,
    status VARCHAR(20) NOT NULL DEFAULT 'PUBLISHED' CHECK (status IN ('DRAFT','PUBLISHED','ARCHIVED')),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_material_branch FOREIGN KEY (branch_id,institution_id,community_id)
        REFERENCES manacommunity.education_branches(id,institution_id,community_id),
    CONSTRAINT fk_education_material_section FOREIGN KEY (section_id,institution_id,community_id)
        REFERENCES manacommunity.education_sections(id,institution_id,community_id),
    CONSTRAINT fk_education_material_year FOREIGN KEY (academic_year_id,institution_id,community_id)
        REFERENCES manacommunity.education_academic_years(id,institution_id,community_id),
    CONSTRAINT fk_education_material_course FOREIGN KEY (course_id,institution_id,community_id)
        REFERENCES manacommunity.education_courses(id,institution_id,community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_learning_materials ON manacommunity.education_learning_materials
    (institution_id,community_id,section_id,course_id,created_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_quizzes (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    instructions TEXT,
    time_limit_minutes INTEGER CHECK (time_limit_minutes IS NULL OR time_limit_minutes > 0),
    passing_percent NUMERIC(5,2) NOT NULL DEFAULT 35 CHECK (passing_percent >= 0 AND passing_percent <= 100),
    status VARCHAR(20) NOT NULL DEFAULT 'PUBLISHED' CHECK (status IN ('DRAFT','PUBLISHED','CLOSED')),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_quiz_branch FOREIGN KEY (branch_id,institution_id,community_id)
        REFERENCES manacommunity.education_branches(id,institution_id,community_id),
    CONSTRAINT fk_education_quiz_section FOREIGN KEY (section_id,institution_id,community_id)
        REFERENCES manacommunity.education_sections(id,institution_id,community_id),
    CONSTRAINT fk_education_quiz_year FOREIGN KEY (academic_year_id,institution_id,community_id)
        REFERENCES manacommunity.education_academic_years(id,institution_id,community_id),
    CONSTRAINT fk_education_quiz_course FOREIGN KEY (course_id,institution_id,community_id)
        REFERENCES manacommunity.education_courses(id,institution_id,community_id),
    CONSTRAINT uq_education_quiz_scope UNIQUE (id,institution_id,community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_quizzes_section ON manacommunity.education_quizzes
    (institution_id,community_id,section_id,status,created_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_quiz_questions (
    id BIGSERIAL PRIMARY KEY,
    quiz_id BIGINT NOT NULL,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    question_id BIGINT NOT NULL REFERENCES manacommunity.education_question_bank(id) ON DELETE CASCADE,
    sequence_number INTEGER NOT NULL CHECK (sequence_number > 0),
    marks NUMERIC(6,2) NOT NULL DEFAULT 1 CHECK (marks > 0),
    CONSTRAINT fk_education_qq_quiz FOREIGN KEY (quiz_id,institution_id,community_id)
        REFERENCES manacommunity.education_quizzes(id,institution_id,community_id) ON DELETE CASCADE,
    UNIQUE (quiz_id, question_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_quiz_attempts (
    id BIGSERIAL PRIMARY KEY,
    quiz_id BIGINT NOT NULL,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    submitted_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    answers JSONB NOT NULL,
    score NUMERIC(8,2) NOT NULL DEFAULT 0,
    max_score NUMERIC(8,2) NOT NULL DEFAULT 0,
    passed BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(20) NOT NULL DEFAULT 'GRADED' CHECK (status IN ('SUBMITTED','GRADED')),
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_attempt_quiz FOREIGN KEY (quiz_id,institution_id,community_id)
        REFERENCES manacommunity.education_quizzes(id,institution_id,community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_attempt_student FOREIGN KEY (student_id,institution_id,community_id)
        REFERENCES manacommunity.education_students(id,institution_id,community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_education_quiz_attempts_student ON manacommunity.education_quiz_attempts
    (quiz_id,student_id,submitted_at DESC);

-- 2. Inter-School & Inter-College Sports Division
ALTER TABLE manacommunity.education_sports_leagues
    ADD COLUMN IF NOT EXISTS division VARCHAR(20) NOT NULL DEFAULT 'SCHOOL' CHECK (division IN ('SCHOOL','COLLEGE','OPEN')),
    ADD COLUMN IF NOT EXISTS description VARCHAR(600);

-- 3. Public & Institution Scholarship Programs
CREATE TABLE IF NOT EXISTS manacommunity.education_scholarship_programs (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    name VARCHAR(180) NOT NULL,
    provider_name VARCHAR(180) NOT NULL,
    description TEXT,
    eligibility_criteria TEXT,
    scope VARCHAR(20) NOT NULL DEFAULT 'INSTITUTION' CHECK (scope IN ('INSTITUTION','NETWORK')),
    award_type VARCHAR(20) NOT NULL DEFAULT 'SCHOLARSHIP' CHECK (award_type IN ('SCHOLARSHIP','CONCESSION')),
    amount NUMERIC(12,2),
    percentage NUMERIC(5,2),
    application_deadline DATE NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('DRAFT','OPEN','CLOSED')),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_education_scholarship_val CHECK ((amount IS NOT NULL AND amount > 0 AND percentage IS NULL) OR (percentage IS NOT NULL AND percentage > 0 AND percentage <= 100 AND amount IS NULL)),
    CONSTRAINT fk_education_scholarship_inst FOREIGN KEY (institution_id,community_id)
        REFERENCES manacommunity.education_institutions(id,community_id),
    CONSTRAINT fk_education_scholarship_year FOREIGN KEY (academic_year_id,institution_id,community_id)
        REFERENCES manacommunity.education_academic_years(id,institution_id,community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_scholarship_applications (
    id BIGSERIAL PRIMARY KEY,
    program_id BIGINT NOT NULL REFERENCES manacommunity.education_scholarship_programs(id) ON DELETE CASCADE,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    applicant_community_id BIGINT NOT NULL,
    applicant_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    statement TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'APPLIED' CHECK (status IN ('APPLIED','SHORTLISTED','AWARDED','REJECTED')),
    reviewed_by BIGINT REFERENCES manacommunity.app_user(id),
    reviewed_at TIMESTAMPTZ,
    review_note VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (program_id, student_id)
);

-- 4. Inter-Community Education Network Feed
CREATE TABLE IF NOT EXISTS manacommunity.education_network_posts (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    author_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    post_type VARCHAR(30) NOT NULL DEFAULT 'ANNOUNCEMENT' CHECK (post_type IN ('ANNOUNCEMENT','EVENT','BEST_PRACTICE','COMPETITION','SEMINAR')),
    title VARCHAR(200) NOT NULL,
    body TEXT NOT NULL,
    visibility VARCHAR(20) NOT NULL DEFAULT 'NETWORK' CHECK (visibility IN ('INSTITUTION','NETWORK')),
    event_date DATE,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','ARCHIVED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_netpost_inst FOREIGN KEY (institution_id,community_id)
        REFERENCES manacommunity.education_institutions(id,community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_network_post_comments (
    id BIGSERIAL PRIMARY KEY,
    post_id BIGINT NOT NULL REFERENCES manacommunity.education_network_posts(id) ON DELETE CASCADE,
    author_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    author_community_id BIGINT NOT NULL,
    body VARCHAR(2000) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 5. Institution SaaS Plans & Subscriptions
CREATE TABLE IF NOT EXISTS manacommunity.education_subscription_plans (
    code VARCHAR(32) PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    monthly_price NUMERIC(12,2) NOT NULL DEFAULT 0,
    annual_price NUMERIC(12,2) NOT NULL DEFAULT 0,
    max_students INTEGER NOT NULL,
    max_branches INTEGER NOT NULL,
    modules JSONB NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE
);

INSERT INTO manacommunity.education_subscription_plans (code, name, monthly_price, annual_price, max_students, max_branches, modules)
VALUES
    ('FREE_PILOT', 'Pilot Starter', 0.00, 0.00, 150, 1, '["ADMIN","STUDENTS","ATTENDANCE","TIMETABLE","FEES","DASHBOARDS","NOTIFICATIONS"]'::jsonb),
    ('STANDARD', 'Standard Campus ERP', 4999.00, 49990.00, 1500, 3, '["ADMIN","STUDENTS","ATTENDANCE","TIMETABLE","FEES","EXAMS","LMS","REPORT_CARDS","CERTIFICATES","LIBRARY","HOSTEL","TRANSPORT","PARENT_GROUPS"]'::jsonb),
    ('CAMPUS_PRO', 'Mana Ecosystem Pro', 14999.00, 149990.00, 25000, 50, '["ALL_ERP","PAYROLL","RFID_DEVICES","ANALYTICS","MANA_BUDDY","ALUMNI","PLACEMENTS","SPORTS_LEAGUES","MARKETPLACE","SCHOLARSHIPS","NETWORK"]'::jsonb)
ON CONFLICT (code) DO NOTHING;

CREATE TABLE IF NOT EXISTS manacommunity.education_institution_subscriptions (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    plan_code VARCHAR(32) NOT NULL REFERENCES manacommunity.education_subscription_plans(code),
    billing_cycle VARCHAR(16) NOT NULL DEFAULT 'MONTHLY' CHECK (billing_cycle IN ('MONTHLY','ANNUAL')),
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('TRIAL','ACTIVE','PAST_DUE','CANCELLED')),
    price NUMERIC(12,2) NOT NULL DEFAULT 0,
    max_students INTEGER NOT NULL,
    max_branches INTEGER NOT NULL,
    starts_on DATE NOT NULL DEFAULT CURRENT_DATE,
    renews_on DATE NOT NULL,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_sub_inst FOREIGN KEY (institution_id,community_id)
        REFERENCES manacommunity.education_institutions(id,community_id),
    UNIQUE (institution_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_subscription_invoices (
    id BIGSERIAL PRIMARY KEY,
    subscription_id BIGINT NOT NULL REFERENCES manacommunity.education_institution_subscriptions(id) ON DELETE CASCADE,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    amount NUMERIC(12,2) NOT NULL,
    currency VARCHAR(8) NOT NULL DEFAULT 'INR',
    billing_period VARCHAR(40) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ISSUED' CHECK (status IN ('ISSUED','PAID','WAIVED')),
    payment_reference VARCHAR(120),
    issued_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    paid_at TIMESTAMPTZ
);

-- Fail-closed tenant isolation & cross-community RLS for V624 tables
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_learning_materials', 'education_quizzes', 'education_quiz_questions', 'education_quiz_attempts',
        'education_institution_subscriptions', 'education_subscription_invoices'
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

ALTER TABLE manacommunity.education_scholarship_programs ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_scholarship_programs FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS education_scholarship_programs_select_policy ON manacommunity.education_scholarship_programs;
DROP POLICY IF EXISTS education_scholarship_programs_write_policy ON manacommunity.education_scholarship_programs;
CREATE POLICY education_scholarship_programs_select_policy ON manacommunity.education_scholarship_programs
    FOR SELECT USING (
        community_id = manacommunity.current_tenant_community_id()
        OR (scope = 'NETWORK' AND status = 'OPEN' AND manacommunity.education_verified_institution_status(institution_id) = 'VERIFIED')
    );
CREATE POLICY education_scholarship_programs_write_policy ON manacommunity.education_scholarship_programs
    FOR ALL USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());

ALTER TABLE manacommunity.education_scholarship_applications ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_scholarship_applications FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS education_scholarship_applications_policy ON manacommunity.education_scholarship_applications;
CREATE POLICY education_scholarship_applications_policy ON manacommunity.education_scholarship_applications
    FOR ALL USING (
        community_id = manacommunity.current_tenant_community_id()
        OR applicant_community_id = manacommunity.current_tenant_community_id()
    )
    WITH CHECK (
        community_id = manacommunity.current_tenant_community_id()
        OR applicant_community_id = manacommunity.current_tenant_community_id()
    );

ALTER TABLE manacommunity.education_network_posts ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_network_posts FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS education_network_posts_select_policy ON manacommunity.education_network_posts;
DROP POLICY IF EXISTS education_network_posts_write_policy ON manacommunity.education_network_posts;
CREATE POLICY education_network_posts_select_policy ON manacommunity.education_network_posts
    FOR SELECT USING (
        community_id = manacommunity.current_tenant_community_id()
        OR (visibility = 'NETWORK' AND status = 'ACTIVE' AND manacommunity.education_verified_institution_status(institution_id) = 'VERIFIED')
    );
CREATE POLICY education_network_posts_write_policy ON manacommunity.education_network_posts
    FOR ALL USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());

ALTER TABLE manacommunity.education_network_post_comments ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_network_post_comments FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS education_network_comments_policy ON manacommunity.education_network_post_comments;
CREATE POLICY education_network_comments_policy ON manacommunity.education_network_post_comments
    FOR ALL USING (
        author_community_id = manacommunity.current_tenant_community_id()
        OR EXISTS (
            SELECT 1 FROM manacommunity.education_network_posts p
            WHERE p.id = post_id
              AND (p.community_id = manacommunity.current_tenant_community_id() OR (p.visibility = 'NETWORK' AND p.status = 'ACTIVE'))
        )
    )
    WITH CHECK (author_community_id = manacommunity.current_tenant_community_id());
