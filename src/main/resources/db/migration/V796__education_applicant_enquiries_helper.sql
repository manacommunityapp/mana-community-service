-- V796: Institution-independent applicant admission enquiry lookup helper
-- Keeps FORCE ROW LEVEL SECURITY intact on education_admission_enquiries while
-- letting My Mana aggregate a signed-in user's own submitted enquiries.
CREATE OR REPLACE FUNCTION manacommunity.education_applicant_enquiries(
    p_email VARCHAR,
    p_phone VARCHAR
)
RETURNS TABLE (
    id BIGINT,
    enquiry_code VARCHAR,
    institution_id BIGINT,
    institution_name VARCHAR,
    applicant_name VARCHAR,
    target_class_name VARCHAR,
    status VARCHAR,
    created_at TIMESTAMPTZ
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT e.id,
           e.enquiry_code,
           e.institution_id,
           i.name AS institution_name,
           e.applicant_name,
           e.target_class_name,
           e.status,
           e.created_at
    FROM manacommunity.education_admission_enquiries e
    JOIN manacommunity.education_institutions i
      ON i.id = e.institution_id AND i.community_id = e.community_id
    WHERE (
        (NULLIF(TRIM(COALESCE(p_email, '')), '') IS NOT NULL AND LOWER(e.email) = LOWER(TRIM(p_email)))
        OR (NULLIF(TRIM(COALESCE(p_phone, '')), '') IS NOT NULL AND TRIM(e.phone) = TRIM(p_phone))
    )
    ORDER BY e.created_at DESC
    LIMIT 50;
$$;

REVOKE ALL ON FUNCTION manacommunity.education_applicant_enquiries(VARCHAR, VARCHAR) FROM PUBLIC;
DO $$
DECLARE
    role_name TEXT;
BEGIN
    EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_applicant_enquiries(VARCHAR, VARCHAR) TO %I', current_user);
    FOREACH role_name IN ARRAY ARRAY['postgres', 'manacommunity', 'manacommunity_app', 'mana_app'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
            EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_applicant_enquiries(VARCHAR, VARCHAR) TO %I', role_name);
        END IF;
    END LOOP;
END $$;
