-- Student profiles, guardian consent, identity cards, records and family communication.
ALTER TABLE manacommunity.education_students
    ADD COLUMN IF NOT EXISTS student_code VARCHAR(60),
    ADD COLUMN IF NOT EXISTS preferred_name VARCHAR(100),
    ADD COLUMN IF NOT EXISTS email VARCHAR(160),
    ADD COLUMN IF NOT EXISTS phone VARCHAR(30),
    ADD COLUMN IF NOT EXISTS address TEXT,
    ADD COLUMN IF NOT EXISTS nationality VARCHAR(80),
    ADD COLUMN IF NOT EXISTS blood_group VARCHAR(8),
    ADD COLUMN IF NOT EXISTS photo_media_id UUID,
    ADD COLUMN IF NOT EXISTS emergency_contact_name VARCHAR(160),
    ADD COLUMN IF NOT EXISTS emergency_contact_phone VARCHAR(30),
    ADD COLUMN IF NOT EXISTS profile_updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

UPDATE manacommunity.education_students
SET student_code = 'STU-' || institution_id || '-' || id
WHERE student_code IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_education_student_code
    ON manacommunity.education_students (institution_id, student_code);

ALTER TABLE manacommunity.education_student_guardians
    ADD COLUMN IF NOT EXISTS is_primary_contact BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS pickup_authorized BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS portal_access BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

CREATE INDEX IF NOT EXISTS idx_education_guardians_user_status
    ON manacommunity.education_student_guardians (community_id, guardian_user_id, status, student_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_education_student_primary_guardian
    ON manacommunity.education_student_guardians (student_id) WHERE is_primary_contact=true;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'uq_education_enrollment_scope'
          AND conrelid = 'manacommunity.education_student_enrollments'::regclass
    ) THEN
        ALTER TABLE manacommunity.education_student_enrollments
            ADD CONSTRAINT uq_education_enrollment_scope UNIQUE (id, institution_id, community_id);
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS manacommunity.education_student_id_cards (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    card_number VARCHAR(60) NOT NULL,
    token_hash CHAR(64) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    issued_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at DATE,
    revoked_at TIMESTAMPTZ,
    issued_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    CONSTRAINT fk_education_id_card_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_id_card_token UNIQUE (token_hash),
    CONSTRAINT uq_education_id_card_scope UNIQUE (id, community_id),
    CONSTRAINT ck_education_id_card_status CHECK (status IN ('ACTIVE','REVOKED','EXPIRED'))
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_education_one_active_id_card_per_student
    ON manacommunity.education_student_id_cards (student_id) WHERE status='ACTIVE';
CREATE INDEX IF NOT EXISTS idx_education_id_card_number
    ON manacommunity.education_student_id_cards (institution_id, card_number, issued_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_student_documents (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    media_id UUID NOT NULL,
    document_type VARCHAR(40) NOT NULL,
    display_name VARCHAR(200) NOT NULL,
    visibility VARCHAR(20) NOT NULL DEFAULT 'GUARDIAN',
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    review_note VARCHAR(1000),
    uploaded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    reviewed_by BIGINT REFERENCES manacommunity.app_user(id),
    uploaded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    reviewed_at TIMESTAMPTZ,
    CONSTRAINT fk_education_document_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_student_document_media UNIQUE (student_id, media_id),
    CONSTRAINT uq_education_document_scope UNIQUE (id, community_id),
    CONSTRAINT ck_education_document_visibility CHECK (visibility IN ('ADMIN','GUARDIAN')),
    CONSTRAINT ck_education_document_status CHECK (status IN ('PENDING','APPROVED','REJECTED'))
);
CREATE INDEX IF NOT EXISTS idx_education_student_documents ON manacommunity.education_student_documents
    (student_id, community_id, status, uploaded_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_attendance_records (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    enrollment_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    attendance_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    note VARCHAR(1000),
    recorded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_attendance_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_attendance_enrollment FOREIGN KEY (enrollment_id, institution_id, community_id)
        REFERENCES manacommunity.education_student_enrollments(id, institution_id, community_id),
    CONSTRAINT fk_education_attendance_section FOREIGN KEY (section_id, institution_id, community_id)
        REFERENCES manacommunity.education_sections(id, institution_id, community_id),
    CONSTRAINT fk_education_attendance_year FOREIGN KEY (academic_year_id, institution_id, community_id)
        REFERENCES manacommunity.education_academic_years(id, institution_id, community_id),
    CONSTRAINT uq_education_attendance_student_day UNIQUE (student_id, attendance_date),
    CONSTRAINT ck_education_attendance_status CHECK (status IN ('PRESENT','ABSENT','LATE','EXCUSED'))
);
CREATE INDEX IF NOT EXISTS idx_education_attendance_history ON manacommunity.education_attendance_records
    (student_id, community_id, attendance_date DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_academic_records (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    course_id BIGINT,
    record_type VARCHAR(30) NOT NULL,
    title VARCHAR(200) NOT NULL,
    grade VARCHAR(30),
    score NUMERIC(8,2),
    maximum_score NUMERIC(8,2),
    comments TEXT,
    achieved_on DATE,
    recorded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_record_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_record_year FOREIGN KEY (academic_year_id, institution_id, community_id)
        REFERENCES manacommunity.education_academic_years(id, institution_id, community_id),
    CONSTRAINT fk_education_record_course FOREIGN KEY (course_id, institution_id, community_id)
        REFERENCES manacommunity.education_courses(id, institution_id, community_id),
    CONSTRAINT ck_education_academic_score CHECK (score IS NULL OR score >= 0),
    CONSTRAINT ck_education_academic_max_score CHECK (maximum_score IS NULL OR maximum_score > 0)
);
CREATE INDEX IF NOT EXISTS idx_education_academic_history ON manacommunity.education_academic_records
    (student_id, community_id, academic_year_id, achieved_on DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_parent_messages (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    recipient_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    sender_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    subject VARCHAR(200) NOT NULL,
    body TEXT NOT NULL,
    message_type VARCHAR(30) NOT NULL DEFAULT 'GENERAL',
    sent_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    read_at TIMESTAMPTZ,
    CONSTRAINT fk_education_message_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_parent_message_scope UNIQUE (id, community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_parent_messages_inbox ON manacommunity.education_parent_messages
    (community_id, recipient_user_id, sent_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_student_transfers (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    from_enrollment_id BIGINT NOT NULL,
    to_enrollment_id BIGINT NOT NULL,
    reason VARCHAR(1000),
    transferred_on DATE NOT NULL,
    transferred_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_transfer_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_education_transfer_from FOREIGN KEY (from_enrollment_id, institution_id, community_id)
        REFERENCES manacommunity.education_student_enrollments(id, institution_id, community_id),
    CONSTRAINT fk_education_transfer_to FOREIGN KEY (to_enrollment_id, institution_id, community_id)
        REFERENCES manacommunity.education_student_enrollments(id, institution_id, community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_student_transfer_history ON manacommunity.education_student_transfers
    (student_id, community_id, transferred_on DESC);

DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_student_id_cards','education_student_documents','education_attendance_records',
        'education_academic_records','education_parent_messages','education_student_transfers'
    ] LOOP
        EXECUTE format('ALTER TABLE manacommunity.%I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.%I', tbl);
        EXECUTE format('CREATE POLICY tenant_community_isolation_policy ON manacommunity.%I USING '
                       '(community_id = manacommunity.current_tenant_community_id()) WITH CHECK '
                       '(community_id = manacommunity.current_tenant_community_id())', tbl);
    END LOOP;
END $$;
