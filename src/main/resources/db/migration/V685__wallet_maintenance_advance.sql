-- The part of a resident's advance kept for maintenance bills.
ALTER TABLE community_resident_wallets
    ADD COLUMN IF NOT EXISTS maintenance_balance NUMERIC(12, 2) NOT NULL DEFAULT 0;
