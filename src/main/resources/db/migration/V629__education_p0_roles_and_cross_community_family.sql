-- P0 Architectural Unblockers:
-- 1. Expand education_institution_members.role length to VARCHAR(30) for granular roles
--    (PRINCIPAL, FINANCE_OFFICER, TRANSPORT_MANAGER, LIBRARIAN, WARDEN).
-- 2. Add SECURITY DEFINER helpers for cross-community multi-child parent & student dashboards
--    so residential community members (e.g. apartments) can view linked children across external school tenants.

ALTER TABLE manacommunity.education_institution_members
    ALTER COLUMN role TYPE VARCHAR(30);

CREATE OR REPLACE FUNCTION manacommunity.education_parent_dashboard_children(p_guardian_user_id BIGINT)
RETURNS TABLE (
    student_id BIGINT,
    admission_number VARCHAR,
    given_name VARCHAR,
    family_name VARCHAR,
    student_status VARCHAR,
    institution_id BIGINT,
    institution_name VARCHAR,
    institution_community_id BIGINT,
    section_id BIGINT,
    section_name VARCHAR,
    academic_year_id BIGINT,
    last_attendance_date DATE,
    last_attendance_status VARCHAR,
    open_learning_tasks BIGINT,
    outstanding_fees NUMERIC
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT s.id AS student_id,
           s.admission_number,
           s.given_name,
           s.family_name,
           s.status AS student_status,
           i.id AS institution_id,
           i.name AS institution_name,
           i.community_id AS institution_community_id,
           e.section_id,
           sec.name AS section_name,
           e.academic_year_id,
           (SELECT ar.attendance_date FROM manacommunity.education_attendance_records ar
            WHERE ar.student_id = s.id AND ar.community_id = s.community_id
            ORDER BY ar.attendance_date DESC LIMIT 1) AS last_attendance_date,
           (SELECT ar.status FROM manacommunity.education_attendance_records ar
            WHERE ar.student_id = s.id AND ar.community_id = s.community_id
            ORDER BY ar.attendance_date DESC LIMIT 1) AS last_attendance_status,
           (SELECT COUNT(*) FROM manacommunity.education_learning_tasks t
            WHERE t.section_id = e.section_id AND t.institution_id = s.institution_id
              AND t.community_id = s.community_id AND t.status = 'PUBLISHED' AND t.due_at >= NOW()) AS open_learning_tasks,
           (SELECT COALESCE(SUM(fi.net_amount - fi.paid_amount), 0) FROM manacommunity.education_fee_invoices fi
            WHERE fi.student_id = s.id AND fi.community_id = s.community_id AND fi.status IN ('ISSUED','PARTIAL')) AS outstanding_fees
    FROM manacommunity.education_student_guardians g
    JOIN manacommunity.education_students s
      ON s.id = g.student_id AND s.institution_id = g.institution_id AND s.community_id = g.community_id
    JOIN manacommunity.education_institutions i
      ON i.id = s.institution_id AND i.community_id = s.community_id
    LEFT JOIN manacommunity.education_student_enrollments e
      ON e.student_id = s.id AND e.institution_id = s.institution_id AND e.community_id = s.community_id AND e.status = 'ACTIVE'
    LEFT JOIN manacommunity.education_sections sec
      ON sec.id = e.section_id AND sec.community_id = e.community_id
    WHERE g.guardian_user_id = p_guardian_user_id
      AND g.status = 'ACTIVE'
      AND g.portal_access = TRUE
    ORDER BY i.name, s.family_name, s.given_name;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_student_dashboard_profiles(p_student_user_id BIGINT)
RETURNS TABLE (
    student_id BIGINT,
    admission_number VARCHAR,
    given_name VARCHAR,
    family_name VARCHAR,
    student_status VARCHAR,
    institution_id BIGINT,
    institution_name VARCHAR,
    institution_community_id BIGINT,
    section_id BIGINT,
    section_name VARCHAR,
    academic_year_id BIGINT,
    open_learning_tasks BIGINT,
    outstanding_fees NUMERIC
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT s.id AS student_id,
           s.admission_number,
           s.given_name,
           s.family_name,
           s.status AS student_status,
           i.id AS institution_id,
           i.name AS institution_name,
           i.community_id AS institution_community_id,
           e.section_id,
           sec.name AS section_name,
           e.academic_year_id,
           (SELECT COUNT(*) FROM manacommunity.education_learning_tasks t
            WHERE t.section_id = e.section_id AND t.institution_id = s.institution_id
              AND t.community_id = s.community_id AND t.status = 'PUBLISHED' AND t.due_at >= NOW()) AS open_learning_tasks,
           (SELECT COALESCE(SUM(fi.net_amount - fi.paid_amount), 0) FROM manacommunity.education_fee_invoices fi
            WHERE fi.student_id = s.id AND fi.community_id = s.community_id AND fi.status IN ('ISSUED','PARTIAL')) AS outstanding_fees
    FROM manacommunity.education_student_accounts sa
    JOIN manacommunity.education_students s
      ON s.id = sa.student_id AND s.institution_id = sa.institution_id AND s.community_id = sa.community_id
    JOIN manacommunity.education_institutions i
      ON i.id = s.institution_id AND i.community_id = s.community_id
    LEFT JOIN manacommunity.education_student_enrollments e
      ON e.student_id = s.id AND e.institution_id = s.institution_id AND e.community_id = s.community_id AND e.status = 'ACTIVE'
    LEFT JOIN manacommunity.education_sections sec
      ON sec.id = e.section_id AND sec.community_id = e.community_id
    WHERE sa.user_id = p_student_user_id
    ORDER BY i.name;
$$;

GRANT EXECUTE ON FUNCTION manacommunity.education_parent_dashboard_children(BIGINT) TO PUBLIC;
GRANT EXECUTE ON FUNCTION manacommunity.education_student_dashboard_profiles(BIGINT) TO PUBLIC;

CREATE OR REPLACE FUNCTION manacommunity.education_user_notifications(
    p_recipient_user_id BIGINT,
    p_unread_only BOOLEAN,
    p_limit INTEGER
)
RETURNS TABLE (
    id BIGINT,
    institution_id BIGINT,
    notification_type VARCHAR,
    title VARCHAR,
    body VARCHAR,
    reference_type VARCHAR,
    reference_id BIGINT,
    read_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT n.id,
           n.institution_id,
           n.notification_type,
           n.title,
           n.body,
           n.reference_type,
           n.reference_id,
           n.read_at,
           n.created_at
    FROM manacommunity.education_notifications n
    WHERE n.recipient_user_id = p_recipient_user_id
      AND (NOT p_unread_only OR n.read_at IS NULL)
    ORDER BY n.created_at DESC
    LIMIT GREATEST(1, LEAST(100, COALESCE(p_limit, 20)));
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_mark_notification_read(
    p_recipient_user_id BIGINT,
    p_notification_id BIGINT
)
RETURNS TABLE (
    id BIGINT,
    institution_id BIGINT,
    community_id BIGINT,
    recipient_user_id BIGINT,
    notification_type VARCHAR,
    title VARCHAR,
    body VARCHAR,
    reference_type VARCHAR,
    reference_id BIGINT,
    read_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    UPDATE manacommunity.education_notifications n
    SET read_at = COALESCE(n.read_at, NOW())
    WHERE n.id = p_notification_id
      AND n.recipient_user_id = p_recipient_user_id
    RETURNING n.id, n.institution_id, n.community_id, n.recipient_user_id,
              n.notification_type, n.title, n.body, n.reference_type,
              n.reference_id, n.read_at, n.created_at;
$$;

GRANT EXECUTE ON FUNCTION manacommunity.education_user_notifications(BIGINT, BOOLEAN, INTEGER) TO PUBLIC;
GRANT EXECUTE ON FUNCTION manacommunity.education_mark_notification_read(BIGINT, BIGINT) TO PUBLIC;
