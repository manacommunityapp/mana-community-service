-- Complete Mana Academy schema: rich program metadata, multi-sessions, instructors, attendance, reviews, certificates

ALTER TABLE academy_program
    ADD COLUMN IF NOT EXISTS learning_type VARCHAR(40) NOT NULL DEFAULT 'WORKSHOP',
    ADD COLUMN IF NOT EXISTS level VARCHAR(30) NOT NULL DEFAULT 'ALL_LEVELS',
    ADD COLUMN IF NOT EXISTS mode VARCHAR(20) NOT NULL DEFAULT 'IN_PERSON',
    ADD COLUMN IF NOT EXISTS location VARCHAR(300),
    ADD COLUMN IF NOT EXISTS online_meeting_url VARCHAR(500),
    ADD COLUMN IF NOT EXISTS summary TEXT,
    ADD COLUMN IF NOT EXISTS prerequisites TEXT,
    ADD COLUMN IF NOT EXISTS target_audience VARCHAR(255),
    ADD COLUMN IF NOT EXISTS tags TEXT,
    ADD COLUMN IF NOT EXISTS cover_image_url VARCHAR(500),
    ADD COLUMN IF NOT EXISTS start_time VARCHAR(20),
    ADD COLUMN IF NOT EXISTS duration_minutes INT NOT NULL DEFAULT 60,
    ADD COLUMN IF NOT EXISTS certificate_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS average_rating NUMERIC(3,2) NOT NULL DEFAULT 5.00,
    ADD COLUMN IF NOT EXISTS review_count INT NOT NULL DEFAULT 0;

ALTER TABLE academy_enrollment
    ADD COLUMN IF NOT EXISTS user_name VARCHAR(150),
    ADD COLUMN IF NOT EXISTS tower VARCHAR(60),
    ADD COLUMN IF NOT EXISTS flat_number VARCHAR(40),
    ADD COLUMN IF NOT EXISTS seat_number INT,
    ADD COLUMN IF NOT EXISTS qr_pass_code VARCHAR(120),
    ADD COLUMN IF NOT EXISTS amount_paid NUMERIC(10,2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS payment_ref VARCHAR(200),
    ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMP;

CREATE TABLE IF NOT EXISTS academy_program_session (
    id                 BIGSERIAL PRIMARY KEY,
    program_id         BIGINT       NOT NULL REFERENCES academy_program(id) ON DELETE CASCADE,
    session_order      INT          NOT NULL DEFAULT 1,
    title              VARCHAR(300) NOT NULL,
    description        TEXT,
    session_date       DATE,
    start_time         VARCHAR(20),
    end_time           VARCHAR(20),
    location           VARCHAR(300),
    meeting_link       VARCHAR(500),
    qr_check_in_token  VARCHAR(120) NOT NULL,
    completed          BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_academy_program_session_program ON academy_program_session(program_id, session_order);

CREATE TABLE IF NOT EXISTS academy_instructor (
    id               BIGSERIAL PRIMARY KEY,
    community_id     BIGINT       NOT NULL,
    user_id          BIGINT       NOT NULL,
    full_name        VARCHAR(150) NOT NULL,
    email            VARCHAR(200),
    phone            VARCHAR(40),
    profession       VARCHAR(150),
    bio              TEXT,
    profile_pic_url  VARCHAR(500),
    tower            VARCHAR(60),
    flat_number      VARCHAR(40),
    skills           TEXT,
    experience_years INT          NOT NULL DEFAULT 0,
    status           VARCHAR(30)  NOT NULL DEFAULT 'APPLIED',
    total_sessions   INT          NOT NULL DEFAULT 0,
    total_learners   INT          NOT NULL DEFAULT 0,
    average_rating   NUMERIC(3,2) NOT NULL DEFAULT 5.00,
    review_count     INT          NOT NULL DEFAULT 0,
    approved_by      BIGINT,
    approved_at      TIMESTAMP,
    rejection_reason TEXT,
    created_at       TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMP    NOT NULL DEFAULT NOW(),
    UNIQUE (community_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_academy_instructor_community_status ON academy_instructor(community_id, status);

CREATE TABLE IF NOT EXISTS academy_attendance (
    id              BIGSERIAL PRIMARY KEY,
    community_id    BIGINT       NOT NULL,
    program_id      BIGINT       NOT NULL REFERENCES academy_program(id) ON DELETE CASCADE,
    session_id      BIGINT,
    enrollment_id   BIGINT       NOT NULL REFERENCES academy_enrollment(id) ON DELETE CASCADE,
    user_id         BIGINT       NOT NULL,
    user_name       VARCHAR(150),
    status          VARCHAR(20)  NOT NULL DEFAULT 'PRESENT',
    check_in_time   TIMESTAMP    NOT NULL DEFAULT NOW(),
    check_in_method VARCHAR(30)  NOT NULL DEFAULT 'QR_SCAN',
    marked_by       BIGINT,
    created_at      TIMESTAMP    NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_academy_attendance_program ON academy_attendance(program_id);
CREATE INDEX IF NOT EXISTS idx_academy_attendance_enrollment ON academy_attendance(enrollment_id);

CREATE TABLE IF NOT EXISTS academy_review (
    id                 BIGSERIAL PRIMARY KEY,
    community_id       BIGINT       NOT NULL,
    program_id         BIGINT       NOT NULL REFERENCES academy_program(id) ON DELETE CASCADE,
    instructor_id      BIGINT,
    user_id            BIGINT       NOT NULL,
    user_name          VARCHAR(150),
    overall_rating     INT          NOT NULL,
    instructor_rating  INT,
    content_rating     INT,
    review_comment     TEXT,
    would_recommend    BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW(),
    UNIQUE (program_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_academy_review_program ON academy_review(program_id);

CREATE TABLE IF NOT EXISTS academy_certificate (
    id                 BIGSERIAL PRIMARY KEY,
    community_id       BIGINT       NOT NULL,
    certificate_number VARCHAR(80)  NOT NULL UNIQUE,
    program_id         BIGINT       NOT NULL REFERENCES academy_program(id) ON DELETE CASCADE,
    enrollment_id      BIGINT       NOT NULL REFERENCES academy_enrollment(id) ON DELETE CASCADE UNIQUE,
    program_title      VARCHAR(300) NOT NULL,
    category_name      VARCHAR(100),
    instructor_name    VARCHAR(150),
    user_id            BIGINT       NOT NULL,
    user_name          VARCHAR(150),
    recipient_flat     VARCHAR(60),
    grade_score        VARCHAR(40),
    skills_acquired    TEXT,
    verification_hash  VARCHAR(128) NOT NULL UNIQUE,
    revoked            BOOLEAN      NOT NULL DEFAULT FALSE,
    issue_date         DATE         NOT NULL DEFAULT CURRENT_DATE,
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_academy_certificate_user ON academy_certificate(user_id);

-- Prevent duplicate PRESENT/attendance rows for the same enrollment + session
CREATE UNIQUE INDEX IF NOT EXISTS uq_academy_attendance_enrollment_session
    ON academy_attendance(enrollment_id, session_id)
    WHERE session_id IS NOT NULL;

-- Instructor approval / rejection / suspension audit history
CREATE TABLE IF NOT EXISTS academy_instructor_approval_history (
    id              BIGSERIAL PRIMARY KEY,
    instructor_id   BIGINT       NOT NULL REFERENCES academy_instructor(id) ON DELETE CASCADE,
    community_id    BIGINT       NOT NULL,
    previous_status VARCHAR(30),
    new_status      VARCHAR(30)  NOT NULL,
    reason          TEXT,
    changed_by      BIGINT       NOT NULL,
    changed_at      TIMESTAMP    NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_academy_instr_hist_instr
    ON academy_instructor_approval_history(instructor_id, changed_at DESC);
