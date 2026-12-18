-- Education P0 gap 2: Parent-teacher meetings + complaint (support ticket) workflow with SLA / escalation.

CREATE TABLE IF NOT EXISTS manacommunity.education_ptm_slots (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    teacher_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    section_id BIGINT,
    slot_date DATE NOT NULL,
    starts_at TIME NOT NULL,
    ends_at TIME NOT NULL,
    mode VARCHAR(12) NOT NULL DEFAULT 'IN_PERSON' CHECK (mode IN ('IN_PERSON','ONLINE')),
    location VARCHAR(200),
    meeting_link VARCHAR(500),
    status VARCHAR(12) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','BOOKED','CANCELLED','COMPLETED')),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_edu_ptm_slot_time CHECK (ends_at > starts_at),
    CONSTRAINT fk_edu_ptm_slot_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_ptm_slot_section FOREIGN KEY (section_id, institution_id, community_id)
        REFERENCES manacommunity.education_sections(id, institution_id, community_id),
    CONSTRAINT uq_edu_ptm_slot_scope UNIQUE (id, institution_id, community_id),
    CONSTRAINT uq_edu_ptm_slot_teacher_time UNIQUE (institution_id, teacher_user_id, slot_date, starts_at)
);

CREATE INDEX IF NOT EXISTS idx_edu_ptm_slot_open
    ON manacommunity.education_ptm_slots (institution_id, community_id, slot_date, status);

CREATE TABLE IF NOT EXISTS manacommunity.education_ptm_bookings (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    slot_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    guardian_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    agenda VARCHAR(500),
    status VARCHAR(12) NOT NULL DEFAULT 'BOOKED' CHECK (status IN ('BOOKED','CANCELLED','COMPLETED','NO_SHOW')),
    outcome_notes VARCHAR(1000),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_ptm_booking_slot FOREIGN KEY (slot_id, institution_id, community_id)
        REFERENCES manacommunity.education_ptm_slots(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_ptm_booking_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);

-- A slot can hold only one live booking: this is the double-booking guard.
CREATE UNIQUE INDEX IF NOT EXISTS uq_edu_ptm_booking_one_active
    ON manacommunity.education_ptm_bookings (slot_id) WHERE status IN ('BOOKED','COMPLETED','NO_SHOW');
CREATE INDEX IF NOT EXISTS idx_edu_ptm_booking_guardian
    ON manacommunity.education_ptm_bookings (institution_id, community_id, guardian_user_id, created_at DESC);

-- Complaint workflow additions on the existing helpdesk table.
ALTER TABLE manacommunity.education_support_tickets
    ADD COLUMN IF NOT EXISTS assignee_user_id BIGINT REFERENCES manacommunity.app_user(id),
    ADD COLUMN IF NOT EXISTS student_id BIGINT,
    ADD COLUMN IF NOT EXISTS due_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS first_response_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS escalated_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_edu_ticket_sla
    ON manacommunity.education_support_tickets (institution_id, community_id, due_at)
    WHERE status IN ('OPEN','IN_PROGRESS') AND escalated_at IS NULL;

CREATE TABLE IF NOT EXISTS manacommunity.education_ticket_comments (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    ticket_id BIGINT NOT NULL REFERENCES manacommunity.education_support_tickets(id) ON DELETE CASCADE,
    author_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    body VARCHAR(1500) NOT NULL,
    internal_note BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_ticket_comment_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_edu_ticket_comment_ticket
    ON manacommunity.education_ticket_comments (ticket_id, created_at);

DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['education_ptm_slots', 'education_ptm_bookings', 'education_ticket_comments'] LOOP
        EXECUTE format('ALTER TABLE manacommunity.%I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.%I', tbl);
        EXECUTE format(
            'CREATE POLICY tenant_community_isolation_policy ON manacommunity.%I '
            || 'USING (community_id = manacommunity.current_tenant_community_id()) '
            || 'WITH CHECK (community_id = manacommunity.current_tenant_community_id())',
            tbl);
    END LOOP;
END $$;
