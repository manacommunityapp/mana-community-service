-- Academic operations: schedules, classroom work, assessment and reporting.
CREATE TABLE IF NOT EXISTS manacommunity.education_timetable_entries (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    teacher_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    day_of_week SMALLINT NOT NULL,
    starts_at TIME NOT NULL,
    ends_at TIME NOT NULL,
    room VARCHAR(100),
    effective_from DATE NOT NULL,
    effective_until DATE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_education_timetable_day CHECK (day_of_week BETWEEN 1 AND 7),
    CONSTRAINT ck_education_timetable_time CHECK (ends_at > starts_at),
    CONSTRAINT ck_education_timetable_dates CHECK (effective_until IS NULL OR effective_until >= effective_from),
    CONSTRAINT fk_education_timetable_branch FOREIGN KEY (branch_id,institution_id,community_id)
        REFERENCES manacommunity.education_branches(id,institution_id,community_id),
    CONSTRAINT fk_education_timetable_section FOREIGN KEY (section_id,institution_id,community_id)
        REFERENCES manacommunity.education_sections(id,institution_id,community_id),
    CONSTRAINT fk_education_timetable_year FOREIGN KEY (academic_year_id,institution_id,community_id)
        REFERENCES manacommunity.education_academic_years(id,institution_id,community_id),
    CONSTRAINT fk_education_timetable_course FOREIGN KEY (course_id,institution_id,community_id)
        REFERENCES manacommunity.education_courses(id,institution_id,community_id),
    CONSTRAINT uq_education_timetable_scope UNIQUE (id,institution_id,community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_timetable_section ON manacommunity.education_timetable_entries
    (institution_id,community_id,section_id,academic_year_id,day_of_week,starts_at) WHERE active=true;
CREATE INDEX IF NOT EXISTS idx_education_timetable_teacher ON manacommunity.education_timetable_entries
    (institution_id,community_id,teacher_user_id,day_of_week,starts_at) WHERE active=true;

ALTER TABLE manacommunity.education_attendance_records
    DROP CONSTRAINT IF EXISTS uq_education_attendance_student_day;
ALTER TABLE manacommunity.education_attendance_records
    ADD COLUMN IF NOT EXISTS timetable_entry_id BIGINT;
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'fk_education_attendance_timetable'
          AND conrelid = 'manacommunity.education_attendance_records'::regclass
    ) THEN
        ALTER TABLE manacommunity.education_attendance_records
            ADD CONSTRAINT fk_education_attendance_timetable FOREIGN KEY (timetable_entry_id,institution_id,community_id)
                REFERENCES manacommunity.education_timetable_entries(id,institution_id,community_id);
    END IF;
END $$;
CREATE UNIQUE INDEX IF NOT EXISTS uq_education_daily_attendance
    ON manacommunity.education_attendance_records(student_id,attendance_date)
    WHERE timetable_entry_id IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_education_timetable_attendance
    ON manacommunity.education_attendance_records(student_id,attendance_date,timetable_entry_id)
    WHERE timetable_entry_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS manacommunity.education_learning_tasks (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    task_type VARCHAR(20) NOT NULL,
    title VARCHAR(200) NOT NULL,
    instructions TEXT NOT NULL,
    assigned_on DATE NOT NULL DEFAULT CURRENT_DATE,
    due_at TIMESTAMPTZ,
    maximum_score NUMERIC(8,2),
    grading_scale_name VARCHAR(80),
    status VARCHAR(20) NOT NULL DEFAULT 'PUBLISHED',
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_education_task_type CHECK (task_type IN ('HOMEWORK','ASSIGNMENT')),
    CONSTRAINT ck_education_task_status CHECK (status IN ('DRAFT','PUBLISHED','CLOSED')),
    CONSTRAINT ck_education_task_score CHECK (maximum_score IS NULL OR maximum_score > 0),
    CONSTRAINT fk_education_task_branch FOREIGN KEY (branch_id,institution_id,community_id)
        REFERENCES manacommunity.education_branches(id,institution_id,community_id),
    CONSTRAINT fk_education_task_section FOREIGN KEY (section_id,institution_id,community_id)
        REFERENCES manacommunity.education_sections(id,institution_id,community_id),
    CONSTRAINT fk_education_task_year FOREIGN KEY (academic_year_id,institution_id,community_id)
        REFERENCES manacommunity.education_academic_years(id,institution_id,community_id),
    CONSTRAINT fk_education_task_course FOREIGN KEY (course_id,institution_id,community_id)
        REFERENCES manacommunity.education_courses(id,institution_id,community_id),
    CONSTRAINT uq_education_task_scope UNIQUE (id,institution_id,community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_learning_tasks ON manacommunity.education_learning_tasks
    (institution_id,community_id,section_id,task_type,status,due_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_learning_submissions (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    task_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    submitted_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    answer_text TEXT,
    media_id UUID,
    status VARCHAR(20) NOT NULL DEFAULT 'SUBMITTED',
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    score NUMERIC(8,2),
    grade VARCHAR(30),
    feedback TEXT,
    graded_by BIGINT REFERENCES manacommunity.app_user(id),
    graded_at TIMESTAMPTZ,
    CONSTRAINT fk_education_submission_task FOREIGN KEY (task_id,institution_id,community_id)
        REFERENCES manacommunity.education_learning_tasks(id,institution_id,community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_submission_student FOREIGN KEY (student_id,institution_id,community_id)
        REFERENCES manacommunity.education_students(id,institution_id,community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_task_student_submission UNIQUE (task_id,student_id),
    CONSTRAINT ck_education_submission_status CHECK (status IN ('SUBMITTED','LATE','GRADED','RETURNED')),
    CONSTRAINT ck_education_submission_score CHECK (score IS NULL OR score >= 0)
);
CREATE INDEX IF NOT EXISTS idx_education_student_submissions ON manacommunity.education_learning_submissions
    (student_id,community_id,submitted_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_examinations (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    exam_date DATE NOT NULL,
    starts_at TIME,
    ends_at TIME,
    maximum_score NUMERIC(8,2) NOT NULL,
    passing_score NUMERIC(8,2),
    grading_scale_name VARCHAR(80),
    instructions TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'SCHEDULED',
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_education_exam_score CHECK (maximum_score > 0 AND (passing_score IS NULL OR (passing_score >= 0 AND passing_score <= maximum_score))),
    CONSTRAINT ck_education_exam_time CHECK (starts_at IS NULL OR ends_at IS NULL OR ends_at > starts_at),
    CONSTRAINT ck_education_exam_status CHECK (status IN ('SCHEDULED','COMPLETED','CANCELLED')),
    CONSTRAINT fk_education_exam_branch FOREIGN KEY (branch_id,institution_id,community_id)
        REFERENCES manacommunity.education_branches(id,institution_id,community_id),
    CONSTRAINT fk_education_exam_section FOREIGN KEY (section_id,institution_id,community_id)
        REFERENCES manacommunity.education_sections(id,institution_id,community_id),
    CONSTRAINT fk_education_exam_year FOREIGN KEY (academic_year_id,institution_id,community_id)
        REFERENCES manacommunity.education_academic_years(id,institution_id,community_id),
    CONSTRAINT fk_education_exam_course FOREIGN KEY (course_id,institution_id,community_id)
        REFERENCES manacommunity.education_courses(id,institution_id,community_id),
    CONSTRAINT uq_education_exam_scope UNIQUE (id,institution_id,community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_exams_section_date ON manacommunity.education_examinations
    (institution_id,community_id,section_id,exam_date);

CREATE TABLE IF NOT EXISTS manacommunity.education_grading_scales (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    minimum_percent NUMERIC(5,2) NOT NULL,
    maximum_percent NUMERIC(5,2) NOT NULL,
    grade VARCHAR(20) NOT NULL,
    description VARCHAR(300),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_education_grade_range CHECK (minimum_percent >= 0 AND maximum_percent <= 100 AND maximum_percent > minimum_percent),
    CONSTRAINT fk_education_grade_institution FOREIGN KEY (institution_id,community_id)
        REFERENCES manacommunity.education_institutions(id,community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_grade_entry UNIQUE (institution_id,name,grade)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_exam_marks (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    examination_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    score NUMERIC(8,2) NOT NULL,
    grade VARCHAR(20),
    remarks VARCHAR(1000),
    graded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    graded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_exam_mark_exam FOREIGN KEY (examination_id,institution_id,community_id)
        REFERENCES manacommunity.education_examinations(id,institution_id,community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_exam_mark_student FOREIGN KEY (student_id,institution_id,community_id)
        REFERENCES manacommunity.education_students(id,institution_id,community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_exam_student_mark UNIQUE (examination_id,student_id),
    CONSTRAINT ck_education_exam_mark_score CHECK (score >= 0)
);
CREATE INDEX IF NOT EXISTS idx_education_exam_marks_student ON manacommunity.education_exam_marks
    (institution_id,community_id,student_id,examination_id);

CREATE TABLE IF NOT EXISTS manacommunity.education_report_cards (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    term VARCHAR(60) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    snapshot JSONB NOT NULL,
    generated_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    generated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_by BIGINT REFERENCES manacommunity.app_user(id),
    published_at TIMESTAMPTZ,
    CONSTRAINT fk_education_report_student FOREIGN KEY (student_id,institution_id,community_id)
        REFERENCES manacommunity.education_students(id,institution_id,community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_report_year FOREIGN KEY (academic_year_id,institution_id,community_id)
        REFERENCES manacommunity.education_academic_years(id,institution_id,community_id),
    CONSTRAINT uq_education_report_student_term UNIQUE (student_id,academic_year_id,term),
    CONSTRAINT ck_education_report_status CHECK (status IN ('DRAFT','PUBLISHED','REVOKED'))
);
CREATE INDEX IF NOT EXISTS idx_education_report_cards_student ON manacommunity.education_report_cards
    (institution_id,community_id,student_id,academic_year_id);

CREATE TABLE IF NOT EXISTS manacommunity.education_certificates (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    certificate_number VARCHAR(80) NOT NULL,
    certificate_type VARCHAR(50) NOT NULL,
    title VARCHAR(200) NOT NULL,
    issued_on DATE NOT NULL DEFAULT CURRENT_DATE,
    media_id UUID,
    verification_hash CHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    issued_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    revoked_by BIGINT REFERENCES manacommunity.app_user(id),
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_certificate_student FOREIGN KEY (student_id,institution_id,community_id)
        REFERENCES manacommunity.education_students(id,institution_id,community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_certificate_number UNIQUE (institution_id,certificate_number),
    CONSTRAINT uq_education_certificate_hash UNIQUE (verification_hash),
    CONSTRAINT ck_education_certificate_status CHECK (status IN ('ACTIVE','REVOKED'))
);

CREATE TABLE IF NOT EXISTS manacommunity.education_virtual_classrooms (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    teacher_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    title VARCHAR(200) NOT NULL,
    provider VARCHAR(40) NOT NULL,
    join_url TEXT NOT NULL,
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'SCHEDULED',
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_education_virtual_time CHECK (ends_at > starts_at),
    CONSTRAINT ck_education_virtual_status CHECK (status IN ('SCHEDULED','LIVE','COMPLETED','CANCELLED')),
    CONSTRAINT fk_education_virtual_branch FOREIGN KEY (branch_id,institution_id,community_id)
        REFERENCES manacommunity.education_branches(id,institution_id,community_id),
    CONSTRAINT fk_education_virtual_section FOREIGN KEY (section_id,institution_id,community_id)
        REFERENCES manacommunity.education_sections(id,institution_id,community_id),
    CONSTRAINT fk_education_virtual_year FOREIGN KEY (academic_year_id,institution_id,community_id)
        REFERENCES manacommunity.education_academic_years(id,institution_id,community_id),
    CONSTRAINT fk_education_virtual_course FOREIGN KEY (course_id,institution_id,community_id)
        REFERENCES manacommunity.education_courses(id,institution_id,community_id),
    CONSTRAINT uq_education_virtual_scope UNIQUE (id,institution_id,community_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_question_bank (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    question_type VARCHAR(30) NOT NULL,
    prompt TEXT NOT NULL,
    choices JSONB,
    answer_key TEXT,
    explanation TEXT,
    difficulty VARCHAR(20) NOT NULL DEFAULT 'MEDIUM',
    marks NUMERIC(8,2) NOT NULL DEFAULT 1,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_question_course FOREIGN KEY (course_id,institution_id,community_id)
        REFERENCES manacommunity.education_courses(id,institution_id,community_id),
    CONSTRAINT ck_education_question_marks CHECK (marks > 0)
);
CREATE INDEX IF NOT EXISTS idx_education_question_bank_course ON manacommunity.education_question_bank
    (institution_id,community_id,course_id,active,difficulty);

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'uq_education_syllabus_scope'
          AND conrelid = 'manacommunity.education_syllabus_units'::regclass
    ) THEN
        ALTER TABLE manacommunity.education_syllabus_units
            ADD CONSTRAINT uq_education_syllabus_scope UNIQUE (id,community_id);
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS manacommunity.education_lesson_plans (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    syllabus_unit_id BIGINT,
    timetable_entry_id BIGINT,
    lesson_date DATE NOT NULL,
    title VARCHAR(200) NOT NULL,
    objectives TEXT,
    lesson_content TEXT,
    materials TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_education_lesson_status CHECK (status IN ('DRAFT','PUBLISHED','COMPLETED','CANCELLED')),
    CONSTRAINT fk_education_lesson_branch FOREIGN KEY (branch_id,institution_id,community_id)
        REFERENCES manacommunity.education_branches(id,institution_id,community_id),
    CONSTRAINT fk_education_lesson_section FOREIGN KEY (section_id,institution_id,community_id)
        REFERENCES manacommunity.education_sections(id,institution_id,community_id),
    CONSTRAINT fk_education_lesson_year FOREIGN KEY (academic_year_id,institution_id,community_id)
        REFERENCES manacommunity.education_academic_years(id,institution_id,community_id),
    CONSTRAINT fk_education_lesson_course FOREIGN KEY (course_id,institution_id,community_id)
        REFERENCES manacommunity.education_courses(id,institution_id,community_id),
    CONSTRAINT fk_education_lesson_syllabus FOREIGN KEY (syllabus_unit_id,community_id)
        REFERENCES manacommunity.education_syllabus_units(id,community_id),
    CONSTRAINT fk_education_lesson_timetable FOREIGN KEY (timetable_entry_id,institution_id,community_id)
        REFERENCES manacommunity.education_timetable_entries(id,institution_id,community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_lesson_plan_section_date ON manacommunity.education_lesson_plans
    (institution_id,community_id,section_id,lesson_date);

DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_timetable_entries','education_learning_tasks','education_learning_submissions',
        'education_examinations','education_grading_scales','education_exam_marks','education_report_cards',
        'education_certificates','education_virtual_classrooms','education_question_bank','education_lesson_plans'
    ] LOOP
        EXECUTE format('ALTER TABLE manacommunity.%I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.%I', tbl);
        EXECUTE format('CREATE POLICY tenant_community_isolation_policy ON manacommunity.%I USING '
                       '(community_id = manacommunity.current_tenant_community_id()) WITH CHECK '
                       '(community_id = manacommunity.current_tenant_community_id())', tbl);
    END LOOP;
END $$;
