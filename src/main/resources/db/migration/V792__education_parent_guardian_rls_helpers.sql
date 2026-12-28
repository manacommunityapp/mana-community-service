-- V792: Institution-independent parent/guardian read helpers matching V638
-- Keeps FORCE ROW LEVEL SECURITY and tenant_community_isolation_policy intact
-- on all education tables while enabling standalone non-resident parents
-- (user.community_id IS NULL) to read ONLY their ACTIVE, portal_access-enabled
-- children's messages, attendance, and academic records.

CREATE OR REPLACE FUNCTION manacommunity.education_parent_inbox(p_guardian_user_id BIGINT)
RETURNS TABLE (
    id BIGINT,
    student_id BIGINT,
    institution_id BIGINT,
    institution_name VARCHAR,
    sender_user_id BIGINT,
    subject VARCHAR,
    body TEXT,
    message_type VARCHAR,
    sent_at TIMESTAMPTZ,
    read_at TIMESTAMPTZ,
    given_name VARCHAR,
    family_name VARCHAR
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT m.id,
           m.student_id,
           m.institution_id,
           i.name AS institution_name,
           m.sender_user_id,
           m.subject,
           m.body,
           m.message_type,
           m.sent_at,
           m.read_at,
           s.given_name,
           s.family_name
    FROM manacommunity.education_parent_messages m
    JOIN manacommunity.education_student_guardians g
      ON g.student_id = m.student_id
     AND g.community_id = m.community_id
     AND g.guardian_user_id = m.recipient_user_id
    JOIN manacommunity.education_students s
      ON s.id = m.student_id
     AND s.community_id = m.community_id
    JOIN manacommunity.education_institutions i
      ON i.id = m.institution_id
     AND i.community_id = m.community_id
    WHERE m.recipient_user_id = p_guardian_user_id
      AND g.status = 'ACTIVE'
      AND g.portal_access = TRUE
    ORDER BY m.sent_at DESC;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_parent_child_attendance(
    p_guardian_user_id BIGINT,
    p_student_id BIGINT
)
RETURNS TABLE (
    id BIGINT,
    institution_id BIGINT,
    student_id BIGINT,
    attendance_date DATE,
    status VARCHAR,
    note VARCHAR,
    section_name VARCHAR,
    academic_year VARCHAR
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT a.id,
           a.institution_id,
           a.student_id,
           a.attendance_date,
           a.status,
           a.note,
           sec.name AS section_name,
           yr.name AS academic_year
    FROM manacommunity.education_attendance_records a
    JOIN manacommunity.education_student_guardians g
      ON g.student_id = a.student_id
     AND g.institution_id = a.institution_id
     AND g.community_id = a.community_id
    JOIN manacommunity.education_sections sec
      ON sec.id = a.section_id
     AND sec.community_id = a.community_id
    JOIN manacommunity.education_academic_years yr
      ON yr.id = a.academic_year_id
     AND yr.community_id = a.community_id
    WHERE g.guardian_user_id = p_guardian_user_id
      AND a.student_id = p_student_id
      AND g.status = 'ACTIVE'
      AND g.portal_access = TRUE
    ORDER BY a.attendance_date DESC;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_parent_child_academics(
    p_guardian_user_id BIGINT,
    p_student_id BIGINT
)
RETURNS TABLE (
    id BIGINT,
    institution_id BIGINT,
    student_id BIGINT,
    record_type VARCHAR,
    title VARCHAR,
    grade VARCHAR,
    score NUMERIC,
    maximum_score NUMERIC,
    comments TEXT,
    achieved_on DATE,
    academic_year VARCHAR,
    course_name VARCHAR
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT r.id,
           r.institution_id,
           r.student_id,
           r.record_type,
           r.title,
           r.grade,
           r.score,
           r.maximum_score,
           r.comments,
           r.achieved_on,
           yr.name AS academic_year,
           c.name AS course_name
    FROM manacommunity.education_academic_records r
    JOIN manacommunity.education_student_guardians g
      ON g.student_id = r.student_id
     AND g.institution_id = r.institution_id
     AND g.community_id = r.community_id
    JOIN manacommunity.education_academic_years yr
      ON yr.id = r.academic_year_id
     AND yr.community_id = r.community_id
    LEFT JOIN manacommunity.education_courses c
      ON c.id = r.course_id
     AND c.community_id = r.community_id
    WHERE g.guardian_user_id = p_guardian_user_id
      AND r.student_id = p_student_id
      AND g.status = 'ACTIVE'
      AND g.portal_access = TRUE
    ORDER BY yr.starts_on DESC, r.achieved_on DESC, r.id DESC;
$$;

REVOKE ALL ON FUNCTION manacommunity.education_parent_inbox(BIGINT) FROM PUBLIC;
REVOKE ALL ON FUNCTION manacommunity.education_parent_child_attendance(BIGINT, BIGINT) FROM PUBLIC;
REVOKE ALL ON FUNCTION manacommunity.education_parent_child_academics(BIGINT, BIGINT) FROM PUBLIC;

DO $$
DECLARE
    role_name TEXT;
BEGIN
    EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_inbox(BIGINT) TO %I', current_user);
    EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_child_attendance(BIGINT, BIGINT) TO %I', current_user);
    EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_child_academics(BIGINT, BIGINT) TO %I', current_user);
    FOREACH role_name IN ARRAY ARRAY['postgres', 'manacommunity', 'manacommunity_app', 'mana_app'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
            EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_inbox(BIGINT) TO %I', role_name);
            EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_child_attendance(BIGINT, BIGINT) TO %I', role_name);
            EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_child_academics(BIGINT, BIGINT) TO %I', role_name);
        END IF;
    END LOOP;
END $$;
