ALTER TABLE manacommunity.data_rights_requests
    ADD COLUMN IF NOT EXISTS community_id BIGINT;

UPDATE manacommunity.data_rights_requests request
SET community_id = app_user.community_id
FROM manacommunity.app_user app_user
WHERE request.user_id = app_user.id
  AND request.community_id IS NULL
  AND app_user.community_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_drr_community_status_created
    ON manacommunity.data_rights_requests (community_id, status, created_at);

DO $$
DECLARE
    tbl TEXT;
    target_tables TEXT[] := ARRAY[
        'visitor_pass', 'tickets', 'notices', 'invoices', 'poll',
        'market_listings', 'market_seller_profiles', 'service_requests',
        'prepaid_meter_accounts', 'move_out_sagas', 'move_slots'
    ];
BEGIN
    FOREACH tbl IN ARRAY target_tables LOOP
        IF EXISTS (
            SELECT 1 FROM information_schema.columns
            WHERE table_schema = 'manacommunity'
              AND table_name = tbl
              AND column_name = 'community_id'
        ) THEN
            EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY', tbl);
            EXECUTE format('DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.%I', tbl);
            EXECUTE format(
                'CREATE POLICY tenant_community_isolation_policy ON manacommunity.%I ' ||
                'USING (community_id = manacommunity.current_tenant_community_id()) ' ||
                'WITH CHECK (community_id = manacommunity.current_tenant_community_id())',
                tbl
            );
        END IF;
    END LOOP;
END $$;