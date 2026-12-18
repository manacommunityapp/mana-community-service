-- Education P2 gap (Vikku parity): bridge education institutions to the platform HRM module instead of duplicating recruitment,
-- appraisal and offboarding. One institution links to one HR organisation of the same community; staff link to HR employees.

CREATE TABLE IF NOT EXISTS manacommunity.education_hr_links (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    hr_organization_id BIGINT NOT NULL,
    linked_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    linked_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_hr_link_inst UNIQUE (institution_id),
    CONSTRAINT uq_edu_hr_link_org UNIQUE (hr_organization_id),
    CONSTRAINT fk_edu_hr_link_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS manacommunity.education_staff_links (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    hr_employee_id BIGINT NOT NULL,
    provisioned_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    offboarding_started_at TIMESTAMPTZ,
    CONSTRAINT uq_edu_staff_link_user UNIQUE (institution_id, user_id),
    CONSTRAINT uq_edu_staff_link_employee UNIQUE (hr_employee_id),
    CONSTRAINT fk_edu_staff_link_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['education_hr_links', 'education_staff_links'] LOOP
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

-- Public careers list for a verified institution's microsite: open postings only, no salary and no applicant data.
CREATE OR REPLACE FUNCTION manacommunity.education_public_vacancies(p_code VARCHAR)
RETURNS TABLE (posting_id BIGINT, title VARCHAR, department VARCHAR, location VARCHAR, employment_type VARCHAR,
               description TEXT, requirements TEXT, openings INT, posted_date DATE, closing_date DATE)
LANGUAGE sql STABLE SECURITY DEFINER SET search_path = manacommunity, pg_catalog AS $$
    SELECT p.id, p.title, p.department, p.location, p.employment_type, p.description, p.requirements, p.openings, p.posted_date, p.closing_date
    FROM manacommunity.education_institutions i
    JOIN manacommunity.education_hr_links l ON l.institution_id = i.id AND l.community_id = i.community_id
    JOIN manacommunity.hr_job_postings p ON p.organization_id = l.hr_organization_id
    WHERE i.code = p_code AND i.status = 'VERIFIED' AND p.status = 'OPEN'
      AND (p.closing_date IS NULL OR p.closing_date >= CURRENT_DATE)
    ORDER BY p.posted_date DESC NULLS LAST, p.id DESC
$$;
GRANT EXECUTE ON FUNCTION manacommunity.education_public_vacancies(VARCHAR) TO PUBLIC;
