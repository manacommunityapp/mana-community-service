-- Fail-closed tenant RLS for V618-V622 education tables plus safe cross-community read helpers.
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_fee_structures', 'education_fee_structure_lines', 'education_installment_plans',
        'education_student_fee_awards', 'education_fee_invoices', 'education_fee_payments',
        'education_fee_refunds', 'education_expenses', 'education_finance_audit',
        'education_library_books', 'education_library_loans', 'education_hostel_rooms',
        'education_hostel_allocations', 'education_transport_routes', 'education_transport_vehicles',
        'education_transport_assignments', 'education_transport_locations', 'education_campus_visitors',
        'education_campus_inventory', 'education_inventory_movements', 'education_canteen_items',
        'education_canteen_orders', 'education_device_attendance_events',
        'education_student_device_credentials', 'education_staff_compensation',
        'education_payroll_runs', 'education_payroll_lines',
        'education_student_accounts', 'education_placement_employers', 'education_placement_jobs',
        'education_placement_applications', 'education_placement_application_history',
        'education_notifications', 'education_parent_groups', 'education_parent_group_members'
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

-- Campus devices allow unauthenticated lookup during device-secret verification before setting app.current_community_id.
ALTER TABLE manacommunity.education_campus_devices ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_campus_devices FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS education_campus_devices_select_policy ON manacommunity.education_campus_devices;
DROP POLICY IF EXISTS education_campus_devices_write_policy ON manacommunity.education_campus_devices;
CREATE POLICY education_campus_devices_select_policy ON manacommunity.education_campus_devices
    FOR SELECT USING (manacommunity.current_tenant_community_id() IS NULL OR community_id = manacommunity.current_tenant_community_id());
CREATE POLICY education_campus_devices_write_policy ON manacommunity.education_campus_devices
    FOR ALL USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());

-- Cross-community readable alumni, marketplace listings, and sports league participation.
ALTER TABLE manacommunity.education_alumni_profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_alumni_profiles FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS education_alumni_profiles_select_policy ON manacommunity.education_alumni_profiles;
DROP POLICY IF EXISTS education_alumni_profiles_write_policy ON manacommunity.education_alumni_profiles;
CREATE POLICY education_alumni_profiles_select_policy ON manacommunity.education_alumni_profiles
    FOR SELECT USING (community_id = manacommunity.current_tenant_community_id() OR (status = 'ACTIVE' AND visibility = 'NETWORK'));
CREATE POLICY education_alumni_profiles_write_policy ON manacommunity.education_alumni_profiles
    FOR ALL USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());

ALTER TABLE manacommunity.education_alumni_connections ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_alumni_connections FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS education_alumni_connections_select_policy ON manacommunity.education_alumni_connections;
DROP POLICY IF EXISTS education_alumni_connections_write_policy ON manacommunity.education_alumni_connections;
CREATE POLICY education_alumni_connections_select_policy ON manacommunity.education_alumni_connections
    FOR SELECT USING (
        community_id = manacommunity.current_tenant_community_id()
        OR recipient_alumni_id IN (
            SELECT id FROM manacommunity.education_alumni_profiles
            WHERE community_id = manacommunity.current_tenant_community_id()
        )
    );
CREATE POLICY education_alumni_connections_write_policy ON manacommunity.education_alumni_connections
    FOR ALL USING (
        community_id = manacommunity.current_tenant_community_id()
        OR recipient_alumni_id IN (
            SELECT id FROM manacommunity.education_alumni_profiles
            WHERE community_id = manacommunity.current_tenant_community_id()
        )
    )
    WITH CHECK (
        community_id = manacommunity.current_tenant_community_id()
        OR recipient_alumni_id IN (
            SELECT id FROM manacommunity.education_alumni_profiles
            WHERE community_id = manacommunity.current_tenant_community_id()
        )
    );

ALTER TABLE manacommunity.education_marketplace_listings ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_marketplace_listings FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS education_marketplace_listings_select_policy ON manacommunity.education_marketplace_listings;
DROP POLICY IF EXISTS education_marketplace_listings_write_policy ON manacommunity.education_marketplace_listings;
CREATE POLICY education_marketplace_listings_select_policy ON manacommunity.education_marketplace_listings
    FOR SELECT USING (community_id = manacommunity.current_tenant_community_id() OR status = 'ACTIVE');
CREATE POLICY education_marketplace_listings_write_policy ON manacommunity.education_marketplace_listings
    FOR ALL USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());

ALTER TABLE manacommunity.education_sports_league_institutions ENABLE ROW LEVEL SECURITY;
ALTER TABLE manacommunity.education_sports_league_institutions FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS education_sports_league_inst_select_policy ON manacommunity.education_sports_league_institutions;
DROP POLICY IF EXISTS education_sports_league_inst_write_policy ON manacommunity.education_sports_league_institutions;
CREATE POLICY education_sports_league_inst_select_policy ON manacommunity.education_sports_league_institutions
    FOR SELECT USING (community_id = manacommunity.current_tenant_community_id() OR status = 'ACCEPTED');
CREATE POLICY education_sports_league_inst_write_policy ON manacommunity.education_sports_league_institutions
    FOR ALL USING (community_id = manacommunity.current_tenant_community_id())
    WITH CHECK (community_id = manacommunity.current_tenant_community_id());

CREATE OR REPLACE FUNCTION manacommunity.education_verified_institution_name(p_institution_id BIGINT)
RETURNS VARCHAR
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = manacommunity, pg_temp
AS $$
    SELECT name
    FROM manacommunity.education_institutions
    WHERE id = p_institution_id
      AND status = 'VERIFIED'
    LIMIT 1;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_verified_institution_status(p_institution_id BIGINT)
RETURNS VARCHAR
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = manacommunity, pg_temp
AS $$
    SELECT status
    FROM manacommunity.education_institutions
    WHERE id = p_institution_id
    LIMIT 1;
$$;

CREATE OR REPLACE FUNCTION manacommunity.education_public_alumni_network()
RETURNS TABLE (
    id BIGINT,
    institution_id BIGINT,
    graduation_year INTEGER,
    qualification VARCHAR,
    course_name VARCHAR,
    current_organization VARCHAR,
    current_title VARCHAR,
    bio VARCHAR,
    available_to_mentor BOOLEAN,
    institution_name VARCHAR,
    given_name VARCHAR,
    family_name VARCHAR
)
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = manacommunity, pg_temp
AS $$
    SELECT p.id, p.institution_id, p.graduation_year, p.qualification, p.course_name,
           p.current_organization, p.current_title, p.bio, p.available_to_mentor,
           i.name AS institution_name, s.given_name, s.family_name
    FROM manacommunity.education_alumni_profiles p
    JOIN manacommunity.education_institutions i
      ON i.id = p.institution_id AND i.community_id = p.community_id
    JOIN manacommunity.education_students s
      ON s.id = p.student_id AND s.community_id = p.community_id
    WHERE p.status = 'ACTIVE'
      AND p.visibility = 'NETWORK'
      AND i.status = 'VERIFIED'
    ORDER BY p.graduation_year DESC
    LIMIT 500;
$$;
