-- Education P2 gap (Vikku parity): house system with an append-only points ledger and leaderboard.

CREATE TABLE IF NOT EXISTS manacommunity.education_houses (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    color VARCHAR(7) CHECK (color IS NULL OR color ~ '^#[0-9A-Fa-f]{6}$'),
    motto VARCHAR(200),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_house_name UNIQUE (institution_id, name),
    CONSTRAINT uq_edu_house_scope UNIQUE (id, institution_id, community_id),
    CONSTRAINT fk_edu_house_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS manacommunity.education_house_members (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    house_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    academic_year_id BIGINT NOT NULL,
    assigned_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_house_member_year UNIQUE (student_id, academic_year_id),
    CONSTRAINT fk_edu_house_member_house FOREIGN KEY (house_id, institution_id, community_id)
        REFERENCES manacommunity.education_houses(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_house_member_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_house_member_year FOREIGN KEY (academic_year_id, institution_id, community_id)
        REFERENCES manacommunity.education_academic_years(id, institution_id, community_id)
);
CREATE INDEX IF NOT EXISTS idx_edu_house_member_house ON manacommunity.education_house_members (institution_id, community_id, house_id, academic_year_id);

CREATE TABLE IF NOT EXISTS manacommunity.education_house_point_categories (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    code VARCHAR(30) NOT NULL,
    name VARCHAR(80) NOT NULL,
    default_points INTEGER NOT NULL DEFAULT 5 CHECK (default_points <> 0),
    allow_negative BOOLEAN NOT NULL DEFAULT FALSE,
    daily_teacher_cap INTEGER CHECK (daily_teacher_cap IS NULL OR daily_teacher_cap > 0),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_edu_house_cat_code UNIQUE (institution_id, code),
    CONSTRAINT uq_edu_house_cat_scope UNIQUE (id, institution_id, community_id),
    CONSTRAINT fk_edu_house_cat_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

-- Append-only ledger: a mistake is corrected by a reversal row, never by editing or deleting.
CREATE TABLE IF NOT EXISTS manacommunity.education_house_points (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    house_id BIGINT NOT NULL,
    student_id BIGINT,
    academic_year_id BIGINT NOT NULL,
    category_id BIGINT NOT NULL,
    points INTEGER NOT NULL CHECK (points <> 0),
    reason VARCHAR(300) NOT NULL,
    source_type VARCHAR(12) NOT NULL DEFAULT 'MANUAL'
        CHECK (source_type IN ('MANUAL','SPORTS','EVENT','EXAM','ATTENDANCE','DISCIPLINE','REVERSAL')),
    source_id BIGINT,
    reverses_id BIGINT REFERENCES manacommunity.education_house_points(id),
    awarded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    awarded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_edu_house_pt_reversal CHECK ((source_type = 'REVERSAL') = (reverses_id IS NOT NULL)),
    CONSTRAINT fk_edu_house_pt_house FOREIGN KEY (house_id, institution_id, community_id)
        REFERENCES manacommunity.education_houses(id, institution_id, community_id),
    CONSTRAINT fk_edu_house_pt_cat FOREIGN KEY (category_id, institution_id, community_id)
        REFERENCES manacommunity.education_house_point_categories(id, institution_id, community_id),
    CONSTRAINT fk_edu_house_pt_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id)
);
-- One reversal per entry, and an automated source can award the same student only once.
CREATE UNIQUE INDEX IF NOT EXISTS uq_edu_house_pt_one_reversal ON manacommunity.education_house_points (reverses_id) WHERE reverses_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_edu_house_pt_source ON manacommunity.education_house_points (institution_id, source_type, source_id, student_id)
    WHERE source_id IS NOT NULL AND source_type <> 'REVERSAL';
CREATE INDEX IF NOT EXISTS idx_edu_house_pt_board ON manacommunity.education_house_points (institution_id, community_id, academic_year_id, house_id);
CREATE INDEX IF NOT EXISTS idx_edu_house_pt_student ON manacommunity.education_house_points (institution_id, community_id, student_id, awarded_at DESC);

CREATE OR REPLACE FUNCTION manacommunity.education_house_points_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'education_house_points is append-only; add a reversal entry instead';
END $$;
DROP TRIGGER IF EXISTS trg_edu_house_points_immutable ON manacommunity.education_house_points;
CREATE TRIGGER trg_edu_house_points_immutable BEFORE UPDATE OR DELETE ON manacommunity.education_house_points
    FOR EACH ROW EXECUTE FUNCTION manacommunity.education_house_points_immutable();

DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['education_houses', 'education_house_members', 'education_house_point_categories', 'education_house_points'] LOOP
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
