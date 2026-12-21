-- The guard who last used each gate tablet, so blocking a lost tablet can sign
-- that guard out everywhere.
ALTER TABLE IF EXISTS manacommunity.gate_offline_device
    ADD COLUMN IF NOT EXISTS last_user_id BIGINT;
