-- Link a procurement supplier record to the Mana account that runs it, so suppliers can see
-- requests for quotes, quote and confirm purchase orders from Mana Partner themselves.
ALTER TABLE IF EXISTS supplier_profiles
    ADD COLUMN IF NOT EXISTS owner_user_id BIGINT;

CREATE INDEX IF NOT EXISTS idx_supplier_profiles_owner_user
    ON supplier_profiles(owner_user_id);
