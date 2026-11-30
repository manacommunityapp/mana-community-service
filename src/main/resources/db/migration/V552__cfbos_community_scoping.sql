-- V552: Add community_id to CFBOS fiscal years, accounts, and cost centres so each
-- community can maintain its own chart of accounts and fiscal calendar independently.
-- Existing rows get community_id = NULL (treated as "unscoped / global" by the app).

-- fiscal year
ALTER TABLE cfbos_fiscal_year ADD COLUMN IF NOT EXISTS community_id BIGINT;
ALTER TABLE cfbos_fiscal_year DROP CONSTRAINT IF EXISTS cfbos_fiscal_year_name_key;
CREATE UNIQUE INDEX IF NOT EXISTS uq_fiscal_year_community_name
    ON cfbos_fiscal_year (community_id, name)
    WHERE community_id IS NOT NULL;

-- account
ALTER TABLE cfbos_account ADD COLUMN IF NOT EXISTS community_id BIGINT;
ALTER TABLE cfbos_account DROP CONSTRAINT IF EXISTS cfbos_account_code_key;
CREATE UNIQUE INDEX IF NOT EXISTS uq_account_community_code
    ON cfbos_account (community_id, code)
    WHERE community_id IS NOT NULL;
-- keep a separate unique index for legacy global (NULL community) accounts
CREATE UNIQUE INDEX IF NOT EXISTS uq_account_global_code
    ON cfbos_account (code)
    WHERE community_id IS NULL;

-- cost centre
ALTER TABLE cfbos_cost_center ADD COLUMN IF NOT EXISTS community_id BIGINT;
ALTER TABLE cfbos_cost_center DROP CONSTRAINT IF EXISTS cfbos_cost_center_code_key;
CREATE UNIQUE INDEX IF NOT EXISTS uq_cost_center_community_code
    ON cfbos_cost_center (community_id, code)
    WHERE community_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_cost_center_global_code
    ON cfbos_cost_center (code)
    WHERE community_id IS NULL;

-- indexes for filtering by community
CREATE INDEX IF NOT EXISTS idx_fiscal_year_community   ON cfbos_fiscal_year (community_id);
CREATE INDEX IF NOT EXISTS idx_account_community       ON cfbos_account     (community_id);
CREATE INDEX IF NOT EXISTS idx_cost_center_community   ON cfbos_cost_center (community_id);
