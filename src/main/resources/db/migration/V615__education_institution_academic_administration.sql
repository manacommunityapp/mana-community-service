-- Education institution onboarding and academic administration foundation.
-- Every row is scoped to a Mana community tenant; composite foreign keys prevent
-- an institution's records from being attached to another tenant's branch/data.

CREATE TABLE IF NOT EXISTS manacommunity.education_institutions (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL REFERENCES manacommunity.community(id),
    name VARCHAR(200) NOT NULL,
    code VARCHAR(50) NOT NULL,
    institution_type VARCHAR(30) NOT NULL,
    board VARCHAR(80),
    registration_number VARCHAR(100),
    contact_name VARCHAR(160) NOT NULL,
    contact_email VARCHAR(160) NOT NULL,
    contact_phone VARCHAR(30),
    address TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING_VERIFICATION',
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    verified_by BIGINT REFERENCES manacommunity.app_user(id),
    verified_at TIMESTAMPTZ,
    rejection_reason VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_education_institution_community_code UNIQUE (community_id, code),
    CONSTRAINT uq_education_institution_id_community UNIQUE (id, community_id)
);

CREATE INDEX IF NOT EXISTS idx_education_institution_community_status
    ON manacommunity.education_institutions (community_id, status, created_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_institution_members (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    role VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_member_institution FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_member_user UNIQUE (institution_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_education_members_user ON manacommunity.education_institution_members (community_id, user_id, status);

CREATE TABLE IF NOT EXISTS manacommunity.education_branches (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    code VARCHAR(40) NOT NULL,
    name VARCHAR(160) NOT NULL,
    address TEXT,
    city VARCHAR(80),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_branch_institution FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_branch_code UNIQUE (institution_id, code),
    CONSTRAINT uq_education_branch_id_scope UNIQUE (id, institution_id, community_id)
);

CREATE INDEX IF NOT EXISTS idx_education_branches_scope ON manacommunity.education_branches (institution_id, community_id, status);

CREATE TABLE IF NOT EXISTS manacommunity.education_verifications (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    submitted_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    reviewed_by BIGINT REFERENCES manacommunity.app_user(id),
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reviewed_at TIMESTAMPTZ,
    review_note VARCHAR(1000),
    CONSTRAINT fk_education_verification_institution FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_verification_id_scope UNIQUE (id, community_id)
);

CREATE INDEX IF NOT EXISTS idx_education_verification_history ON manacommunity.education_verifications
    (institution_id, community_id, submitted_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_verification_evidence (
    id BIGSERIAL PRIMARY KEY,
    verification_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    media_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_evidence_verification FOREIGN KEY (verification_id, community_id)
        REFERENCES manacommunity.education_verifications(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_verification_media UNIQUE (verification_id, media_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_academic_years (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    name VARCHAR(60) NOT NULL,
    starts_on DATE NOT NULL,
    ends_on DATE NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PLANNED',
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_education_year_dates CHECK (ends_on > starts_on),
    CONSTRAINT fk_education_year_institution FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_year_name UNIQUE (institution_id, name),
    CONSTRAINT uq_education_year_scope UNIQUE (id, institution_id, community_id)
);

CREATE INDEX IF NOT EXISTS idx_education_years_scope ON manacommunity.education_academic_years
    (institution_id, community_id, status, starts_on);
CREATE UNIQUE INDEX IF NOT EXISTS uq_education_one_active_year_per_institution
    ON manacommunity.education_academic_years (institution_id, community_id)
    WHERE status = 'ACTIVE';

CREATE TABLE IF NOT EXISTS manacommunity.education_departments (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    code VARCHAR(40) NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(1000),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_department_institution FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_department_code UNIQUE (institution_id, code),
    CONSTRAINT uq_education_department_scope UNIQUE (id, institution_id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_courses (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    department_id BIGINT,
    code VARCHAR(40) NOT NULL,
    name VARCHAR(160) NOT NULL,
    description VARCHAR(2000),
    grade_level VARCHAR(40),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_course_institution FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_course_department FOREIGN KEY (department_id, institution_id, community_id)
        REFERENCES manacommunity.education_departments(id, institution_id, community_id),
    CONSTRAINT uq_education_course_code UNIQUE (institution_id, code),
    CONSTRAINT uq_education_course_scope UNIQUE (id, institution_id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_classes (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    grade_level VARCHAR(40) NOT NULL,
    name VARCHAR(100) NOT NULL,
    code VARCHAR(40) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_class_branch FOREIGN KEY (branch_id, institution_id, community_id)
        REFERENCES manacommunity.education_branches(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_class_code UNIQUE (branch_id, code),
    CONSTRAINT uq_education_class_scope UNIQUE (id, institution_id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_sections (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    class_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    name VARCHAR(40) NOT NULL,
    capacity INTEGER NOT NULL DEFAULT 0,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_education_section_capacity CHECK (capacity >= 0),
    CONSTRAINT fk_education_section_class FOREIGN KEY (class_id, institution_id, community_id)
        REFERENCES manacommunity.education_classes(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_section_branch FOREIGN KEY (branch_id, institution_id, community_id)
        REFERENCES manacommunity.education_branches(id, institution_id, community_id),
    CONSTRAINT fk_education_section_year FOREIGN KEY (academic_year_id, institution_id, community_id)
        REFERENCES manacommunity.education_academic_years(id, institution_id, community_id),
    CONSTRAINT uq_education_section_year UNIQUE (class_id, academic_year_id, name),
    CONSTRAINT uq_education_section_scope UNIQUE (id, institution_id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_students (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    admission_number VARCHAR(60) NOT NULL,
    given_name VARCHAR(100) NOT NULL,
    family_name VARCHAR(100),
    date_of_birth DATE,
    gender VARCHAR(30),
    admission_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'APPLIED',
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_student_branch FOREIGN KEY (branch_id, institution_id, community_id)
        REFERENCES manacommunity.education_branches(id, institution_id, community_id),
    CONSTRAINT uq_education_student_admission_number UNIQUE (institution_id, admission_number),
    CONSTRAINT uq_education_student_scope UNIQUE (id, institution_id, community_id)
);

CREATE INDEX IF NOT EXISTS idx_education_students_scope_status ON manacommunity.education_students
    (institution_id, community_id, branch_id, status, family_name, given_name);

CREATE TABLE IF NOT EXISTS manacommunity.education_student_guardians (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    guardian_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    relationship VARCHAR(40) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    consented_at TIMESTAMPTZ,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_guardian_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_student_guardian UNIQUE (student_id, guardian_user_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_student_enrollments (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    enrolled_on DATE NOT NULL DEFAULT CURRENT_DATE,
    ended_on DATE,
    transfer_reason VARCHAR(1000),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_enrollment_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_enrollment_section FOREIGN KEY (section_id, institution_id, community_id)
        REFERENCES manacommunity.education_sections(id, institution_id, community_id),
    CONSTRAINT fk_education_enrollment_year FOREIGN KEY (academic_year_id, institution_id, community_id)
        REFERENCES manacommunity.education_academic_years(id, institution_id, community_id),
    CONSTRAINT fk_education_enrollment_branch FOREIGN KEY (branch_id, institution_id, community_id)
        REFERENCES manacommunity.education_branches(id, institution_id, community_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_education_active_student_year ON manacommunity.education_student_enrollments
    (student_id, academic_year_id) WHERE status = 'ACTIVE';

CREATE TABLE IF NOT EXISTS manacommunity.education_curricula (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    class_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_curriculum_branch FOREIGN KEY (branch_id, institution_id, community_id)
        REFERENCES manacommunity.education_branches(id, institution_id, community_id),
    CONSTRAINT fk_education_curriculum_class FOREIGN KEY (class_id, institution_id, community_id)
        REFERENCES manacommunity.education_classes(id, institution_id, community_id),
    CONSTRAINT fk_education_curriculum_course FOREIGN KEY (course_id, institution_id, community_id)
        REFERENCES manacommunity.education_courses(id, institution_id, community_id),
    CONSTRAINT fk_education_curriculum_year FOREIGN KEY (academic_year_id, institution_id, community_id)
        REFERENCES manacommunity.education_academic_years(id, institution_id, community_id),
    CONSTRAINT uq_education_curriculum UNIQUE (branch_id, class_id, course_id, academic_year_id),
    CONSTRAINT uq_education_curriculum_scope UNIQUE (id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_syllabus_units (
    id BIGSERIAL PRIMARY KEY,
    curriculum_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    sequence_number INTEGER NOT NULL,
    title VARCHAR(200) NOT NULL,
    topics TEXT,
    learning_outcomes TEXT,
    starts_on DATE,
    ends_on DATE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_syllabus_curriculum FOREIGN KEY (curriculum_id, community_id)
        REFERENCES manacommunity.education_curricula(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_syllabus_sequence UNIQUE (curriculum_id, sequence_number)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_calendar_events (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    academic_year_id BIGINT,
    section_id BIGINT,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    event_type VARCHAR(30) NOT NULL,
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ NOT NULL,
    all_day BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_education_calendar_times CHECK (ends_at > starts_at),
    CONSTRAINT fk_education_calendar_branch FOREIGN KEY (branch_id, institution_id, community_id)
        REFERENCES manacommunity.education_branches(id, institution_id, community_id),
    CONSTRAINT fk_education_calendar_year FOREIGN KEY (academic_year_id, institution_id, community_id)
        REFERENCES manacommunity.education_academic_years(id, institution_id, community_id),
    CONSTRAINT fk_education_calendar_section FOREIGN KEY (section_id, institution_id, community_id)
        REFERENCES manacommunity.education_sections(id, institution_id, community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_teacher_allocations (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    teacher_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    allocated_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_allocation_branch FOREIGN KEY (branch_id, institution_id, community_id)
        REFERENCES manacommunity.education_branches(id, institution_id, community_id),
    CONSTRAINT fk_education_allocation_year FOREIGN KEY (academic_year_id, institution_id, community_id)
        REFERENCES manacommunity.education_academic_years(id, institution_id, community_id),
    CONSTRAINT fk_education_allocation_section FOREIGN KEY (section_id, institution_id, community_id)
        REFERENCES manacommunity.education_sections(id, institution_id, community_id),
    CONSTRAINT fk_education_allocation_course FOREIGN KEY (course_id, institution_id, community_id)
        REFERENCES manacommunity.education_courses(id, institution_id, community_id),
    CONSTRAINT uq_education_teacher_section_course UNIQUE (academic_year_id, section_id, course_id, teacher_user_id)
);

-- Student, admissions, and family-linked records fail closed when tenant context is absent.
DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_institutions', 'education_institution_members', 'education_branches',
        'education_verifications', 'education_verification_evidence', 'education_academic_years',
        'education_departments', 'education_courses', 'education_classes', 'education_sections',
        'education_students', 'education_student_guardians', 'education_student_enrollments',
        'education_curricula', 'education_syllabus_units', 'education_calendar_events',
        'education_teacher_allocations'
    ] LOOP
        EXECUTE format('ALTER TABLE manacommunity.%I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.%I', tbl);
        EXECUTE format('CREATE POLICY tenant_community_isolation_policy ON manacommunity.%I USING '
                       '(community_id = manacommunity.current_tenant_community_id()) WITH CHECK '
                       '(community_id = manacommunity.current_tenant_community_id())', tbl);
    END LOOP;
END $$;
