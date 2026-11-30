-- Keep the Envers history table aligned with the audited CFBOS account entity.
-- Existing revisions have no values for these fields, so the new columns stay nullable.
ALTER TABLE manacommunity.cfbos_account_aud
    ADD COLUMN IF NOT EXISTS community_id BIGINT;

ALTER TABLE manacommunity.cfbos_account_aud
    ADD COLUMN IF NOT EXISTS requires_cost_center BOOLEAN;
