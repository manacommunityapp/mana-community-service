-- P1 High-Value EduSys Parity & Unified Payment Gateway Alignment
-- 1. Bulk Academic-Year Student Promotions (education_student_promotions)
-- 2. Public Admission Enquiry Form & 1-click Enquiry -> Student conversion
-- 3. QR Bus Boarding / Drop-off Logs (education_transport_boarding_logs)
-- 4. Exam Invigilator Allocation (education_exam_invigilators)
-- 5. Shared Payment Adapter columns on education_fee_payments (Cashfree + Razorpay)
-- 6. SECURITY DEFINER helpers for public admissions & scheduled billing/dunning jobs

-- 1. Bulk Academic-Year Student Promotions
CREATE TABLE IF NOT EXISTS manacommunity.education_student_promotions (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    from_enrollment_id BIGINT NOT NULL REFERENCES manacommunity.education_student_enrollments(id),
    to_enrollment_id BIGINT REFERENCES manacommunity.education_student_enrollments(id),
    from_academic_year_id BIGINT NOT NULL,
    to_academic_year_id BIGINT,
    from_section_id BIGINT NOT NULL,
    to_section_id BIGINT,
    action VARCHAR(20) NOT NULL CHECK (action IN ('PROMOTED', 'GRADUATED')),
    reason VARCHAR(300),
    promoted_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    promoted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_promo_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_promotions_inst ON manacommunity.education_student_promotions
    (institution_id, community_id, promoted_at DESC);

-- 2. Public Admission Enquiries: allow anonymous submissions (created_by nullable) & track converted student
ALTER TABLE manacommunity.education_admission_enquiries
    ALTER COLUMN created_by DROP NOT NULL;
ALTER TABLE manacommunity.education_admission_enquiries
    ADD COLUMN IF NOT EXISTS converted_student_id BIGINT;

CREATE OR REPLACE FUNCTION manacommunity.education_public_institution_by_code(p_code VARCHAR)
RETURNS TABLE (
    institution_id BIGINT,
    community_id BIGINT,
    code VARCHAR,
    name VARCHAR,
    institution_type VARCHAR,
    contact_email VARCHAR,
    contact_phone VARCHAR
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT i.id AS institution_id,
           i.community_id,
           i.code,
           i.name,
           i.institution_type,
           i.contact_email,
           i.contact_phone
    FROM manacommunity.education_institutions i
    WHERE UPPER(i.code) = UPPER(p_code)
      AND i.status = 'VERIFIED'
    LIMIT 1;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_public_institution_branches(p_code VARCHAR)
RETURNS TABLE (
    branch_id BIGINT,
    code VARCHAR,
    name VARCHAR,
    city VARCHAR
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT b.id AS branch_id,
           b.code,
           b.name,
           b.city
    FROM manacommunity.education_branches b
    JOIN manacommunity.education_institutions i
      ON i.id = b.institution_id AND i.community_id = b.community_id
    WHERE UPPER(i.code) = UPPER(p_code)
      AND i.status = 'VERIFIED'
      AND b.status = 'ACTIVE'
    ORDER BY b.id;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_submit_public_enquiry(
    p_code VARCHAR,
    p_branch_id BIGINT,
    p_enquiry_code VARCHAR,
    p_applicant_name VARCHAR,
    p_guardian_name VARCHAR,
    p_phone VARCHAR,
    p_email VARCHAR,
    p_target_class VARCHAR,
    p_source VARCHAR,
    p_notes TEXT
)
RETURNS TABLE (
    id BIGINT,
    enquiry_code VARCHAR,
    institution_id BIGINT,
    institution_name VARCHAR,
    status VARCHAR,
    created_at TIMESTAMPTZ
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
DECLARE
    v_inst_id BIGINT;
    v_comm_id BIGINT;
    v_inst_name VARCHAR;
    v_branch_id BIGINT;
    v_new_id BIGINT;
    v_created TIMESTAMPTZ;
BEGIN
    SELECT i.id, i.community_id, i.name
      INTO v_inst_id, v_comm_id, v_inst_name
    FROM manacommunity.education_institutions i
    WHERE UPPER(i.code) = UPPER(p_code)
      AND i.status = 'VERIFIED'
    LIMIT 1;

    IF v_inst_id IS NULL THEN
        RAISE EXCEPTION 'Verified institution not found for code %', p_code;
    END IF;

    IF p_branch_id IS NOT NULL THEN
        SELECT b.id INTO v_branch_id
        FROM manacommunity.education_branches b
        WHERE b.id = p_branch_id
          AND b.institution_id = v_inst_id
          AND b.community_id = v_comm_id
          AND b.status = 'ACTIVE';
    END IF;

    IF v_branch_id IS NULL THEN
        SELECT b.id INTO v_branch_id
        FROM manacommunity.education_branches b
        WHERE b.institution_id = v_inst_id
          AND b.community_id = v_comm_id
          AND b.status = 'ACTIVE'
        ORDER BY b.id
        LIMIT 1;
    END IF;

    IF v_branch_id IS NULL THEN
        RAISE EXCEPTION 'No active branch found for institution %', p_code;
    END IF;

    PERFORM set_config('app.current_community_id', v_comm_id::TEXT, true);

    INSERT INTO manacommunity.education_admission_enquiries (
        institution_id, community_id, branch_id, enquiry_code,
        applicant_name, guardian_name, phone, email,
        target_class_name, source, notes, created_by
    ) VALUES (
        v_inst_id, v_comm_id, v_branch_id, p_enquiry_code,
        p_applicant_name, p_guardian_name, p_phone, p_email,
        p_target_class, COALESCE(NULLIF(TRIM(p_source), ''), 'PUBLIC_PORTAL'), p_notes, NULL
    )
    RETURNING education_admission_enquiries.id, education_admission_enquiries.created_at
      INTO v_new_id, v_created;

    RETURN QUERY
    SELECT v_new_id, p_enquiry_code, v_inst_id, v_inst_name, 'NEW'::VARCHAR, v_created;
END;
$$;

GRANT EXECUTE ON FUNCTION manacommunity.education_public_institution_by_code(VARCHAR) TO PUBLIC;
GRANT EXECUTE ON FUNCTION manacommunity.education_public_institution_branches(VARCHAR) TO PUBLIC;
GRANT EXECUTE ON FUNCTION manacommunity.education_submit_public_enquiry(VARCHAR, BIGINT, VARCHAR, VARCHAR, VARCHAR, VARCHAR, VARCHAR, VARCHAR, VARCHAR, TEXT) TO PUBLIC;

-- 3. QR Bus Boarding / Drop-off Logs
CREATE TABLE IF NOT EXISTS manacommunity.education_transport_boarding_logs (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    vehicle_id BIGINT NOT NULL REFERENCES manacommunity.education_transport_vehicles(id) ON DELETE CASCADE,
    route_id BIGINT NOT NULL REFERENCES manacommunity.education_transport_routes(id) ON DELETE CASCADE,
    student_id BIGINT NOT NULL,
    event_type VARCHAR(20) NOT NULL CHECK (event_type IN ('BOARDED', 'DROPPED')),
    stop_name VARCHAR(120),
    scan_method VARCHAR(20) NOT NULL DEFAULT 'QR' CHECK (scan_method IN ('QR', 'MANUAL')),
    qr_token_hash VARCHAR(64),
    latitude NUMERIC(10, 7),
    longitude NUMERIC(10, 7),
    recorded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_boarding_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_boarding_vehicle ON manacommunity.education_transport_boarding_logs
    (institution_id, community_id, vehicle_id, recorded_at DESC);
CREATE INDEX IF NOT EXISTS idx_edu_boarding_student ON manacommunity.education_transport_boarding_logs
    (institution_id, community_id, student_id, recorded_at DESC);

-- 4. Exam Invigilator Allocation
CREATE TABLE IF NOT EXISTS manacommunity.education_exam_invigilators (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    examination_id BIGINT NOT NULL,
    teacher_user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    room VARCHAR(60),
    duty_role VARCHAR(20) NOT NULL DEFAULT 'INVIGILATOR' CHECK (duty_role IN ('CHIEF', 'INVIGILATOR', 'RELIEVER')),
    assigned_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_invig_exam FOREIGN KEY (examination_id, institution_id, community_id)
        REFERENCES manacommunity.education_examinations(id, institution_id, community_id) ON DELETE CASCADE,
    UNIQUE (examination_id, teacher_user_id)
);
CREATE INDEX IF NOT EXISTS idx_edu_invigilators_exam ON manacommunity.education_exam_invigilators
    (institution_id, community_id, examination_id);

-- 5. Payment Gateway Adapter Metadata on education_fee_payments (Cashfree + Razorpay)
ALTER TABLE manacommunity.education_fee_payments
    ADD COLUMN IF NOT EXISTS gateway_provider VARCHAR(20);
ALTER TABLE manacommunity.education_fee_payments
    ADD COLUMN IF NOT EXISTS payment_session_id VARCHAR(255);

-- 6. SECURITY DEFINER tenant discovery helper for background EducationBillingScheduler
CREATE OR REPLACE FUNCTION manacommunity.education_verified_institution_tenants()
RETURNS TABLE (
    institution_id BIGINT,
    community_id BIGINT,
    created_by BIGINT
)
LANGUAGE sql
SECURITY DEFINER
SET search_path = manacommunity, pg_catalog
AS $$
    SELECT i.id AS institution_id,
           i.community_id,
           i.created_by
    FROM manacommunity.education_institutions i
    WHERE i.status = 'VERIFIED'
    ORDER BY i.id;
$$;
GRANT EXECUTE ON FUNCTION manacommunity.education_verified_institution_tenants() TO PUBLIC;

-- 7. Fail-closed tenant RLS for new V630 tables
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_student_promotions',
        'education_transport_boarding_logs',
        'education_exam_invigilators'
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
