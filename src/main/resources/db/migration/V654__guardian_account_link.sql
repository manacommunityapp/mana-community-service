-- The member account a guardian entry belongs to, when it is known.
ALTER TABLE guardian_authorizations ADD COLUMN IF NOT EXISTS user_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_guardian_auth_user ON guardian_authorizations (user_id);
