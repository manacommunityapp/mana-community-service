-- V794: Institution-independent parent/guardian fee invoice & payment read helpers
-- Keeps FORCE ROW LEVEL SECURITY and tenant_community_isolation_policy intact
-- on education_fee_invoices and education_fee_payments while enabling standalone
-- non-resident parents to inspect ONLY their ACTIVE, portal_access-enabled
-- children's fee status and payment receipts.

CREATE OR REPLACE FUNCTION manacommunity.education_parent_child_fee_invoices(
    p_guardian_user_id BIGINT,
    p_student_id BIGINT
)
RETURNS TABLE (
    id BIGINT,
    institution_id BIGINT,
    student_id BIGINT,
    academic_year VARCHAR,
    gross_amount NUMERIC,
    discount_amount NUMERIC,
    net_amount NUMERIC,
    paid_amount NUMERIC,
    status VARCHAR,
    created_at TIMESTAMPTZ
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT fi.id,
           fi.institution_id,
           fi.student_id,
           yr.name AS academic_year,
           fi.gross_amount,
           fi.discount_amount,
           fi.net_amount,
           fi.paid_amount,
           fi.status,
           fi.created_at
    FROM manacommunity.education_fee_invoices fi
    JOIN manacommunity.education_student_guardians g
      ON g.student_id = fi.student_id
     AND g.institution_id = fi.institution_id
     AND g.community_id = fi.community_id
    JOIN manacommunity.education_academic_years yr
      ON yr.id = fi.academic_year_id
     AND yr.community_id = fi.community_id
    WHERE g.guardian_user_id = p_guardian_user_id
      AND fi.student_id = p_student_id
      AND g.status = 'ACTIVE'
      AND g.portal_access = TRUE
    ORDER BY fi.created_at DESC, fi.id DESC;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_parent_child_fee_payments(
    p_guardian_user_id BIGINT,
    p_student_id BIGINT
)
RETURNS TABLE (
    id BIGINT,
    fee_invoice_id BIGINT,
    amount NUMERIC,
    method VARCHAR,
    reference VARCHAR,
    status VARCHAR,
    verified BOOLEAN,
    created_at TIMESTAMPTZ
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT fp.id,
           fp.fee_invoice_id,
           fp.amount,
           fp.method,
           fp.reference,
           fp.status,
           fp.verified,
           fp.created_at
    FROM manacommunity.education_fee_payments fp
    JOIN manacommunity.education_fee_invoices fi
      ON fi.id = fp.fee_invoice_id
     AND fi.institution_id = fp.institution_id
     AND fi.community_id = fp.community_id
    JOIN manacommunity.education_student_guardians g
      ON g.student_id = fi.student_id
     AND g.institution_id = fi.institution_id
     AND g.community_id = fi.community_id
    WHERE g.guardian_user_id = p_guardian_user_id
      AND fi.student_id = p_student_id
      AND g.status = 'ACTIVE'
      AND g.portal_access = TRUE
    ORDER BY fp.created_at DESC, fp.id DESC;
$$;

REVOKE ALL ON FUNCTION manacommunity.education_parent_child_fee_invoices(BIGINT, BIGINT) FROM PUBLIC;
REVOKE ALL ON FUNCTION manacommunity.education_parent_child_fee_payments(BIGINT, BIGINT) FROM PUBLIC;

DO $$
DECLARE
    role_name TEXT;
BEGIN
    EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_child_fee_invoices(BIGINT, BIGINT) TO %I', current_user);
    EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_child_fee_payments(BIGINT, BIGINT) TO %I', current_user);
    FOREACH role_name IN ARRAY ARRAY['postgres', 'manacommunity', 'manacommunity_app', 'mana_app'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
            EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_child_fee_invoices(BIGINT, BIGINT) TO %I', role_name);
            EXECUTE format('GRANT EXECUTE ON FUNCTION manacommunity.education_parent_child_fee_payments(BIGINT, BIGINT) TO %I', role_name);
        END IF;
    END LOOP;
END $$;
