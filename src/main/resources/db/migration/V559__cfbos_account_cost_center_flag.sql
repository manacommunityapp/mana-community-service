-- Adds a flag to enforce cost-centre tagging on specific accounts.
ALTER TABLE cfbos_account
    ADD COLUMN IF NOT EXISTS requires_cost_center BOOLEAN NOT NULL DEFAULT FALSE;
