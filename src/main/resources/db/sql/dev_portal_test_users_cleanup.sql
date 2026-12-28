-- =============================================================================
-- DEV / QA ONLY — Cleanup Dedicated Portal Test Accounts
-- =============================================================================
-- Removes ONLY the 13 qa.*@example.test accounts created by
-- dev_portal_test_users.sql (plus their hr_employees / hr_employee_roles /
-- user_society_role / app_user_roles rows). Leaves loadtest*@example.test,
-- real accounts, global roles, and role_permissions untouched.
--
-- How to run:
--   psql "$DEV_DATABASE_URL" -v ON_ERROR_STOP=1 \
--     -f src/main/resources/db/sql/dev_portal_test_users_cleanup.sql
-- =============================================================================

\set ON_ERROR_STOP on

BEGIN;

SET LOCAL search_path TO manacommunity, public;

DO $$
DECLARE
    v_emails TEXT[] := ARRAY[
        'qa.resident@example.test',
        'qa.community.admin@example.test',
        'qa.vendor@example.test',
        'qa.sports@example.test',
        'qa.healthcare@example.test',
        'qa.partner@example.test',
        'qa.ops@example.test',
        'qa.workforce@example.test',
        'qa.edu.admin@example.test',
        'qa.edu.principal@example.test',
        'qa.edu.teacher@example.test',
        'qa.edu.parent@example.test',
        'qa.edu.student@example.test'
    ];
    v_deleted INT;
BEGIN
    DELETE FROM hr_employee_roles
     WHERE employee_id IN (
         SELECT id FROM hr_employees
          WHERE mana_user_id IN (
              SELECT id FROM app_user WHERE LOWER(email) = ANY(v_emails)
          )
     );

    DELETE FROM hr_employees
     WHERE mana_user_id IN (
         SELECT id FROM app_user WHERE LOWER(email) = ANY(v_emails)
     );

    DELETE FROM user_society_role
     WHERE user_id IN (
         SELECT id FROM app_user WHERE LOWER(email) = ANY(v_emails)
     );

    DELETE FROM app_user_roles
     WHERE user_id IN (
         SELECT id FROM app_user WHERE LOWER(email) = ANY(v_emails)
     );

    DELETE FROM app_user
     WHERE LOWER(email) = ANY(v_emails);

    GET DIAGNOSTICS v_deleted = ROW_COUNT;
    RAISE NOTICE 'Removed % DEV QA portal test accounts.', v_deleted;
END;
$$;

COMMIT;
