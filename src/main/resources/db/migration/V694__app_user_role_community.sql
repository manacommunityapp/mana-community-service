-- Switching society rewrites app_user.community_id, which used to move the account's roles (ADMIN and so on)
-- along with it. This records the society those roles are held in, from the first switch onwards.
-- Left empty, the roles belong to the account's current society.
--
-- Accounts that switched before this column existed have already had community_id rewritten, and nothing here
-- can tell which society they started in. Find them in the audit history:
--   SELECT id FROM manacommunity.app_user_aud GROUP BY id HAVING COUNT(DISTINCT community_id) > 1;
ALTER TABLE manacommunity.app_user
    ADD COLUMN IF NOT EXISTS role_community_id BIGINT;
