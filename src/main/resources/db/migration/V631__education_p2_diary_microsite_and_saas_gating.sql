-- P2 Ecosystem Consolidation:
-- 1. Digital Diary & Guardian Acknowledgments (education_digital_diary_entries, education_digital_diary_acks)
-- 2. Module-Level SaaS Feature Gating (module_overrides on education_institution_subscriptions + enriched plan modules)
-- 3. Public Institution Micro-site (Guest View) SECURITY DEFINER read helpers reusing horizontal Mana Events, Ticketing, Gallery & Sports

-- 1. Digital Diary
CREATE TABLE IF NOT EXISTS manacommunity.education_digital_diary_entries (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT NOT NULL,
    section_id BIGINT NOT NULL,
    student_id BIGINT,
    diary_date DATE NOT NULL DEFAULT CURRENT_DATE,
    entry_type VARCHAR(24) NOT NULL DEFAULT 'CLASSWORK'
        CHECK (entry_type IN ('CLASSWORK', 'HOMEWORK_NOTE', 'BEHAVIOUR', 'REMARK', 'CIRCULAR')),
    title VARCHAR(180) NOT NULL,
    notes TEXT NOT NULL,
    media_id UUID,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_diary_section FOREIGN KEY (section_id, institution_id, community_id)
        REFERENCES manacommunity.education_sections(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_diary_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_edu_diary_scope UNIQUE (id, institution_id, community_id)
);
CREATE INDEX IF NOT EXISTS idx_edu_diary_section_date ON manacommunity.education_digital_diary_entries
    (institution_id, community_id, section_id, diary_date DESC, id DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_digital_diary_acks (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    diary_entry_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    guardian_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    note VARCHAR(400),
    acknowledged_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_diary_ack_entry FOREIGN KEY (diary_entry_id, institution_id, community_id)
        REFERENCES manacommunity.education_digital_diary_entries(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_diary_ack_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE,
    UNIQUE (diary_entry_id, student_id, guardian_user_id)
);

-- 2. Module-Level SaaS Feature Gating Overrides + Enriched Plan Modules
ALTER TABLE manacommunity.education_institution_subscriptions
    ADD COLUMN IF NOT EXISTS module_overrides JSONB NOT NULL DEFAULT '{}'::jsonb;

UPDATE manacommunity.education_subscription_plans
SET modules = '["ADMIN","STUDENTS","ATTENDANCE","TIMETABLE","FEES","DASHBOARDS","NOTIFICATIONS","DIARY","MICROSITE"]'::jsonb
WHERE code = 'FREE_PILOT';

UPDATE manacommunity.education_subscription_plans
SET modules = '["ADMIN","STUDENTS","ATTENDANCE","TIMETABLE","FEES","DASHBOARDS","NOTIFICATIONS","DIARY","MICROSITE","EXAMS","LMS","OBE","REPORT_CARDS","CERTIFICATES","LIBRARY","HOSTEL","TRANSPORT","PARENT_GROUPS","EVENTS_BRIDGE","GALLERY"]'::jsonb
WHERE code = 'STANDARD';

UPDATE manacommunity.education_subscription_plans
SET modules = '["ALL_ERP","ADMIN","STUDENTS","ATTENDANCE","TIMETABLE","FEES","DASHBOARDS","NOTIFICATIONS","DIARY","MICROSITE","EXAMS","LMS","OBE","REPORT_CARDS","CERTIFICATES","LIBRARY","HOSTEL","TRANSPORT","PARENT_GROUPS","EVENTS_BRIDGE","SPORTS_BRIDGE","GALLERY","PAYROLL","RFID_DEVICES","ANALYTICS","MANA_BUDDY","ALUMNI","PLACEMENTS","SPORTS_LEAGUES","MARKETPLACE","SCHOLARSHIPS","NETWORK"]'::jsonb
WHERE code = 'CAMPUS_PRO';

-- 3. Public Institution Micro-site (Guest View) SECURITY DEFINER Helpers
CREATE OR REPLACE FUNCTION manacommunity.education_public_microsite_courses(p_code VARCHAR)
RETURNS TABLE (
    course_id BIGINT,
    code VARCHAR,
    name VARCHAR,
    grade_level VARCHAR,
    description TEXT
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT c.id AS course_id, c.code, c.name, c.grade_level, c.description
    FROM manacommunity.education_courses c
    JOIN manacommunity.education_institutions i
      ON i.id = c.institution_id AND i.community_id = c.community_id
    WHERE UPPER(i.code) = UPPER(p_code)
      AND i.status = 'VERIFIED'
      AND c.active = TRUE
    ORDER BY c.grade_level NULLS LAST, c.name
    LIMIT 60;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_public_microsite_events(p_code VARCHAR)
RETURNS TABLE (
    event_id BIGINT,
    event_category VARCHAR,
    title VARCHAR,
    description TEXT,
    start_date VARCHAR,
    end_date VARCHAR,
    venue VARCHAR,
    location VARCHAR,
    price_type VARCHAR,
    price DOUBLE PRECISION,
    ticket_categories_count BIGINT,
    gallery_count BIGINT
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT e.id AS event_id,
           l.event_category,
           e.title,
           e.description,
           e.start_date::VARCHAR,
           e.end_date::VARCHAR,
           e.venue,
           e.location,
           e.price_type,
           e.price,
           (SELECT COUNT(*) FROM manacommunity.event_ticket_categories tc WHERE tc.event_id = e.id AND tc.is_active = TRUE) AS ticket_categories_count,
           (SELECT COUNT(*) FROM manacommunity.event_gallery_item gi WHERE gi.event_id = e.id) AS gallery_count
    FROM manacommunity.education_community_event_links l
    JOIN manacommunity.education_institutions i
      ON i.id = l.institution_id AND i.community_id = l.community_id
    JOIN manacommunity.event_community e
      ON e.id = l.event_id
    WHERE UPPER(i.code) = UPPER(p_code)
      AND i.status = 'VERIFIED'
    ORDER BY e.start_date DESC NULLS LAST, l.id DESC
    LIMIT 24;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_public_microsite_gallery(p_code VARCHAR)
RETURNS TABLE (
    gallery_id BIGINT,
    event_id BIGINT,
    event_title VARCHAR,
    url VARCHAR,
    thumbnail_url VARCHAR,
    album_name VARCHAR,
    caption VARCHAR,
    featured BOOLEAN,
    created_at TIMESTAMP
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT gi.id AS gallery_id,
           gi.event_id,
           e.title AS event_title,
           gi.url,
           gi.thumbnail_url,
           gi.album_name,
           gi.caption,
           COALESCE(gi.featured, FALSE) AS featured,
           gi.created_at
    FROM manacommunity.event_gallery_item gi
    JOIN manacommunity.education_community_event_links l
      ON l.event_id = gi.event_id AND l.community_id = gi.community_id
    JOIN manacommunity.education_institutions i
      ON i.id = l.institution_id AND i.community_id = l.community_id
    JOIN manacommunity.event_community e
      ON e.id = gi.event_id
    WHERE UPPER(i.code) = UPPER(p_code)
      AND i.status = 'VERIFIED'
    ORDER BY COALESCE(gi.featured, FALSE) DESC, gi.created_at DESC
    LIMIT 30;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_public_microsite_sports(p_code VARCHAR)
RETURNS TABLE (
    sports_tournament_id BIGINT,
    division VARCHAR,
    tournament_name VARCHAR,
    sport_name VARCHAR,
    start_date DATE,
    end_date DATE,
    status VARCHAR
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT l.sports_tournament_id,
           l.division,
           t.name AS tournament_name,
           NULL::VARCHAR AS sport_name,
           t.event_date_start,
           t.event_date_end,
           t.registration_status
    FROM manacommunity.education_sports_tournament_links l
    JOIN manacommunity.education_institutions i
      ON i.id = l.institution_id AND i.community_id = l.community_id
    JOIN manacommunity.sports_tournament t
      ON t.id = l.sports_tournament_id
    WHERE UPPER(i.code) = UPPER(p_code)
      AND i.status = 'VERIFIED'
    ORDER BY l.created_at DESC
    LIMIT 20;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_public_microsite_stats(p_code VARCHAR)
RETURNS TABLE (
    branches_count BIGINT,
    courses_count BIGINT,
    events_count BIGINT,
    sports_count BIGINT,
    alumni_count BIGINT
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT
        (SELECT COUNT(*) FROM manacommunity.education_branches b WHERE b.institution_id = i.id AND b.community_id = i.community_id AND b.status = 'ACTIVE'),
        (SELECT COUNT(*) FROM manacommunity.education_courses c WHERE c.institution_id = i.id AND c.community_id = i.community_id AND c.active = TRUE),
        (SELECT COUNT(*) FROM manacommunity.education_community_event_links l WHERE l.institution_id = i.id AND l.community_id = i.community_id),
        (SELECT COUNT(*) FROM manacommunity.education_sports_tournament_links s WHERE s.institution_id = i.id AND s.community_id = i.community_id),
        (SELECT COUNT(*) FROM manacommunity.education_alumni_profiles a WHERE a.institution_id = i.id AND a.community_id = i.community_id AND a.status = 'ACTIVE' AND a.visibility = 'NETWORK')
    FROM manacommunity.education_institutions i
    WHERE UPPER(i.code) = UPPER(p_code)
      AND i.status = 'VERIFIED'
    LIMIT 1;
$$;

GRANT EXECUTE ON FUNCTION manacommunity.education_public_microsite_courses(VARCHAR) TO PUBLIC;
GRANT EXECUTE ON FUNCTION manacommunity.education_public_microsite_events(VARCHAR) TO PUBLIC;
GRANT EXECUTE ON FUNCTION manacommunity.education_public_microsite_gallery(VARCHAR) TO PUBLIC;
GRANT EXECUTE ON FUNCTION manacommunity.education_public_microsite_sports(VARCHAR) TO PUBLIC;
GRANT EXECUTE ON FUNCTION manacommunity.education_public_microsite_stats(VARCHAR) TO PUBLIC;

-- 4. Fail-closed tenant RLS for V631 Digital Diary tables
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_digital_diary_entries',
        'education_digital_diary_acks'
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
