-- READ-ONLY. Accounts that still open with a password that many people were given.
--
-- When an admin created an account without a password, the server used to set the same one for everybody:
-- 'TempPass123!' from 2026-07-21, 'Pass1234' from 2026-08-17 to 2026-12-03 in this service, and 'TempPass123!' in
-- mana-community-auth until 2026-12-25. New accounts now get a random password that nobody sees, and people choose
-- their own with "Forgot password".
--
-- Whoever is listed can be signed in to by anybody who knows these passwords. Run it on the database of each service.
-- It needs the pgcrypto extension (V307 installs it here) and takes about a tenth of a second for each account and
-- password.
--
-- To close an account's shared password, replace it with a random one (this changes data; the person then uses
-- "Forgot password", so check first that their email address works):
--   UPDATE app_user SET password_hash = crypt(encode(gen_random_bytes(24), 'hex'), gen_salt('bf', 10)) WHERE id IN (...);
SET search_path TO manacommunity, public;

SELECT u.id, u.full_name, u.email, u.role, u.community_id, u.is_active, u.created_at
FROM app_user u
CROSS JOIN (VALUES ('TempPass123!'), ('Pass1234')) AS shared(password)
-- crypt() refuses a hash of another kind, so only BCrypt ones are compared.
WHERE CASE WHEN u.password_hash LIKE '$2a$%' THEN crypt(shared.password, u.password_hash) = u.password_hash ELSE FALSE END
ORDER BY (u.role ILIKE '%ADMIN%') DESC, u.community_id, u.id;
