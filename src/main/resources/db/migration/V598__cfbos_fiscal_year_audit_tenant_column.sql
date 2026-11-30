-- Keep the Envers history table aligned with the community-scoped fiscal year entity.
-- Historical revisions predate community scoping, so this column remains nullable.
ALTER TABLE manacommunity.cfbos_fiscal_year_aud
    ADD COLUMN IF NOT EXISTS community_id BIGINT;
