-- Bridge Mana Education directly into Mana's existing horizontal Sports (sports_tournament / sports_event)
-- and Events (event_community, ticketing, cultural, sponsors, budgets, gallery) modules instead of duplicating them.

CREATE TABLE IF NOT EXISTS manacommunity.education_sports_tournament_links (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    sports_tournament_id BIGINT NOT NULL REFERENCES manacommunity.sports_tournament(id) ON DELETE CASCADE,
    sports_event_id BIGINT REFERENCES manacommunity.sports_event(id) ON DELETE SET NULL,
    division VARCHAR(20) NOT NULL DEFAULT 'INTER_SCHOOL'
        CHECK (division IN ('SCHOOL','COLLEGE','INTER_SCHOOL','INTER_COLLEGE','OPEN')),
    academic_year_id BIGINT,
    visibility VARCHAR(20) NOT NULL DEFAULT 'NETWORK'
        CHECK (visibility IN ('INSTITUTION','NETWORK')),
    notes VARCHAR(500),
    linked_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_stl_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_stl_inst_tourn UNIQUE (institution_id, sports_tournament_id)
);

CREATE INDEX IF NOT EXISTS idx_education_stl_inst_div
    ON manacommunity.education_sports_tournament_links(institution_id, division);

CREATE TABLE IF NOT EXISTS manacommunity.education_community_event_links (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    event_id BIGINT NOT NULL REFERENCES manacommunity.event_community(id) ON DELETE CASCADE,
    event_category VARCHAR(30) NOT NULL DEFAULT 'ANNUAL_DAY'
        CHECK (event_category IN ('ANNUAL_DAY','CULTURAL_FEST','SPORTS_DAY','CONVOCATION','SCIENCE_EXPO','ALUMNI_MEET','PTM','OTHER')),
    academic_year_id BIGINT,
    visibility VARCHAR(20) NOT NULL DEFAULT 'INSTITUTION'
        CHECK (visibility IN ('INSTITUTION','NETWORK')),
    notes VARCHAR(500),
    linked_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_education_cel_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_education_cel_inst_event UNIQUE (institution_id, event_id)
);

CREATE INDEX IF NOT EXISTS idx_education_cel_inst_cat
    ON manacommunity.education_community_event_links(institution_id, event_category);

-- Fail-closed tenant isolation + cross-community read for verified NETWORK links
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_sports_tournament_links',
        'education_community_event_links'
    ] LOOP
        EXECUTE format('ALTER TABLE manacommunity.%I ENABLE ROW LEVEL SECURITY;', tbl);
        EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY;', tbl);
        EXECUTE format('DROP POLICY IF EXISTS %I_select_policy ON manacommunity.%I;', tbl, tbl);
        EXECUTE format('DROP POLICY IF EXISTS %I_write_policy ON manacommunity.%I;', tbl, tbl);
        EXECUTE format(
            'CREATE POLICY %I_select_policy ON manacommunity.%I FOR SELECT USING (' ||
            'community_id = manacommunity.current_tenant_community_id() ' ||
            'OR (visibility = ''NETWORK'' AND manacommunity.education_verified_institution_status(institution_id) = ''VERIFIED''));',
            tbl, tbl
        );
        EXECUTE format(
            'CREATE POLICY %I_write_policy ON manacommunity.%I FOR ALL ' ||
            'USING (community_id = manacommunity.current_tenant_community_id()) ' ||
            'WITH CHECK (community_id = manacommunity.current_tenant_community_id());',
            tbl, tbl
        );
    END LOOP;
END $$;
