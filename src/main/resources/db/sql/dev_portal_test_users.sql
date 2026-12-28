-- =============================================================================
-- DEV / QA ONLY — Dedicated Portal Test Accounts (Idempotent Seed Script)
-- =============================================================================
-- Location: src/main/resources/db/sql/ (NOT under db/migration/, so Flyway
--           will NEVER execute this automatically in any environment).
--
-- Purpose:  Creates dedicated @example.test accounts for testing all portals
--           behind sign-in on DEV/LOCAL databases, matching the exact role and
--           permission rules in @manacommunityapp/auth-sdk (access.ts) and
--           @manacommunityapp/types (roles.ts, permissions.ts).
--
-- Security: NO plaintext password or reusable BCrypt hash is committed here.
--           Supply your own BCrypt hash at runtime via psql variable.
--
-- Notes:
--   - Does NOT create a SUPER_ADMIN account (use the existing dev super admin).
--   - Defaults to community invite_code = 'GENERAL' (all 44 modules enabled
--     on dev, so module-gated portals like Sports, Health, Home Services,
--     Operations, Education, and Marketplace pass their module checks).
--   - Safe to re-run: preserves existing rows and syncs roles, permissions,
--     and user_society_role idempotently.
--
-- How to generate a BCrypt hash locally (do not commit the output):
--   htpasswd -nbBC 10 "" 'YOUR_STRONG_DEV_PASSWORD' | tr -d ':\n' | sed 's/^\$2y/\$2a/'
--   # or with Python (pip install bcrypt):
--   python3 -c "import bcrypt; print(bcrypt.hashpw(b'YOUR_STRONG_DEV_PASSWORD', bcrypt.gensalt(10)).decode())"
--
-- How to run:
--   psql "$DEV_DATABASE_URL" \
--     -v ON_ERROR_STOP=1 \
--     -v dev_password_hash='$2a$10$REPLACE_WITH_YOUR_BCRYPT_HASH' \
--     -v community_invite_code='GENERAL' \
--     -f src/main/resources/db/sql/dev_portal_test_users.sql
--
-- Cleanup:
--   psql "$DEV_DATABASE_URL" -v ON_ERROR_STOP=1 \
--     -f src/main/resources/db/sql/dev_portal_test_users_cleanup.sql
-- =============================================================================

\set ON_ERROR_STOP on
\if :{?dev_password_hash}
\else
  \set dev_password_hash ''
\endif
\if :{?community_invite_code}
\else
  \set community_invite_code 'GENERAL'
\endif

BEGIN;

SET LOCAL search_path TO manacommunity, public;
SET LOCAL mana.dev_password_hash = :'dev_password_hash';
SET LOCAL mana.community_invite_code = :'community_invite_code';

DO $$
DECLARE
    v_password_hash TEXT := COALESCE(current_setting('mana.dev_password_hash', true), '');
    v_invite_code   TEXT := COALESCE(NULLIF(BTRIM(current_setting('mana.community_invite_code', true)), ''), 'GENERAL');
    v_community_id  BIGINT;
    v_now           TIMESTAMP := NOW();
    v_user_role_id  BIGINT;
    v_role_id       BIGINT;
    v_user_id       BIGINT;
    v_hr_org_id     BIGINT;
    v_hr_emp_id     BIGINT;
    v_rec           RECORD;
    v_perm          RECORD;
BEGIN
    -- 1. Safety guards: require a valid BCrypt hash (no hardcoded passwords).
    IF v_password_hash !~ '^\$2[aby]\$[0-9]{2}\$.{53}$' THEN
        RAISE EXCEPTION
            'Invalid or missing dev_password_hash. Pass a valid 60-char BCrypt hash via: -v dev_password_hash=''$2a$10$...''';
    END IF;

    -- 2. Resolve target community (defaults to GENERAL, which has all 44 modules enabled on dev).
    SELECT id
      INTO v_community_id
      FROM community
     WHERE invite_code = v_invite_code
     LIMIT 1;

    IF v_community_id IS NULL THEN
        RAISE EXCEPTION
            'Community with invite_code=% not found. Pass -v community_invite_code=<CODE>.', v_invite_code;
    END IF;

    -- 3. Ensure required global roles exist (roles table has no inline unique constraint in V592).
    FOR v_rec IN
        SELECT * FROM (VALUES
            ('USER'),
            ('MEMBER'),
            ('COMMUNITY_ADMIN'),
            ('VENDOR_ADMIN'),
            ('SPORTS_ADMIN'),
            ('HEALTHCARE_ADMIN'),
            ('SERVICE_PROVIDER'),
            ('SECURITY_GUARD'),
            ('HR_ADMIN'),
            ('EDUCATION_ADMIN'),
            ('PRINCIPAL'),
            ('TEACHER'),
            ('PARENT'),
            ('STUDENT')
        ) AS t(role_name)
    LOOP
        IF NOT EXISTS (
            SELECT 1
              FROM roles
             WHERE UPPER(name) = v_rec.role_name
               AND community_id IS NULL
        ) THEN
            INSERT INTO roles (name, community_id)
            VALUES (v_rec.role_name, NULL);
        END IF;
    END LOOP;

    SELECT id INTO v_user_role_id
      FROM roles
     WHERE UPPER(name) = 'USER'
       AND community_id IS NULL
     ORDER BY id
     LIMIT 1;

    -- 4. Ensure portal-gate permissions exist in role_permissions (aligned with auth-sdk/src/access.ts).
    FOR v_perm IN
        SELECT * FROM (VALUES
            -- Community Admin
            ('COMMUNITY_ADMIN', 'View Admin'),
            ('COMMUNITY_ADMIN', 'View Admin Dashboard'),
            ('COMMUNITY_ADMIN', 'Manage Communities'),
            ('COMMUNITY_ADMIN', 'Manage Roles'),
            ('COMMUNITY_ADMIN', 'Verify KYC'),
            ('COMMUNITY_ADMIN', 'View Events'),
            ('COMMUNITY_ADMIN', 'View Finance'),
            ('COMMUNITY_ADMIN', 'Manage Tickets'),
            ('COMMUNITY_ADMIN', 'View Resource Booking'),
            -- Vendor
            ('VENDOR_ADMIN', 'Manage Vendors'),
            ('VENDOR_ADMIN', 'View Commerce Vendors'),
            ('VENDOR_ADMIN', 'View Commerce Products'),
            ('VENDOR_ADMIN', 'View Commerce Orders'),
            ('VENDOR_ADMIN', 'View Commerce Inventory'),
            ('VENDOR_ADMIN', 'View Commerce Settlements'),
            ('VENDOR_ADMIN', 'View Commerce Analytics'),
            -- Sports
            ('SPORTS_ADMIN', 'View Sports Main'),
            ('SPORTS_ADMIN', 'View Sports Menu'),
            ('SPORTS_ADMIN', 'Create/Edit Sports Main'),
            ('SPORTS_ADMIN', 'View Event Registrations'),
            ('SPORTS_ADMIN', 'View Live Auction'),
            ('SPORTS_ADMIN', 'View Teams Dashboard'),
            -- Healthcare (role HEALTHCARE_ADMIN alone is NOT in HEALTHCARE_OFFICE_ROLES;
            -- auth-sdk requires View Healthcare Admin / Manage Healthcare permissions)
            ('HEALTHCARE_ADMIN', 'View Healthcare Admin'),
            ('HEALTHCARE_ADMIN', 'Manage Healthcare'),
            -- Service Provider
            ('SERVICE_PROVIDER', 'Manage Worker'),
            ('SERVICE_PROVIDER', 'View Service Catalog'),
            ('SERVICE_PROVIDER', 'View Service Providers'),
            ('SERVICE_PROVIDER', 'View Service Requests'),
            ('SERVICE_PROVIDER', 'View Work Orders'),
            -- Operations / Security Gate
            ('SECURITY_GUARD', 'Manage Gate'),
            ('SECURITY_GUARD', 'View Safety'),
            ('SECURITY_GUARD', 'View Guards'),
            ('SECURITY_GUARD', 'View Parking'),
            ('SECURITY_GUARD', 'Manage Parking'),
            ('SECURITY_GUARD', 'View Visitors'),
            -- Workforce / HRM
            ('HR_ADMIN', 'View HRM'),
            ('HR_ADMIN', 'Manage HRM'),
            ('HR_ADMIN', 'Manage Worker'),
            -- Education (all roles)
            ('EDUCATION_ADMIN', 'View Education'),
            ('EDUCATION_ADMIN', 'Manage Education'),
            ('PRINCIPAL',       'View Education'),
            ('PRINCIPAL',       'Manage Education'),
            ('TEACHER',         'View Education'),
            ('PARENT',          'View Education'),
            ('STUDENT',         'View Education'),
            -- Resident marketplace access (when MARKETPLACE module is enabled)
            ('MEMBER',          'View Marketplace'),
            ('MEMBER',          'View Feed'),
            ('MEMBER',          'View Events'),
            ('MEMBER',          'View Sports Main')
        ) AS p(role_name, permission_key)
    LOOP
        SELECT id INTO v_role_id
          FROM roles
         WHERE UPPER(name) = v_perm.role_name
           AND community_id IS NULL
         ORDER BY id
         LIMIT 1;

        IF NOT EXISTS (
            SELECT 1
              FROM role_permissions
             WHERE UPPER(role) = v_perm.role_name
               AND permission_key = v_perm.permission_key
               AND user_id IS NULL
        ) THEN
            INSERT INTO role_permissions (role, role_id, permission_key, user_id)
            VALUES (v_perm.role_name, v_role_id, v_perm.permission_key, NULL);
        END IF;
    END LOOP;

    -- 5. Seed the 13 dedicated portal QA users (one per portal + Education roles).
    FOR v_rec IN
        SELECT * FROM (VALUES
            ('qa.resident@example.test',        'QA Resident',         '9000000101', 'MEMBER',           'OTHER', 'A', '101', 'Resident',     'Owner'),
            ('qa.community.admin@example.test', 'QA Community Admin',  '9000000102', 'COMMUNITY_ADMIN',  'OTHER', 'A', '102', 'Resident',     'Owner'),
            ('qa.vendor@example.test',          'QA Vendor Admin',     '9000000103', 'VENDOR_ADMIN',     'OTHER', NULL, NULL, 'Non-Resident', NULL),
            ('qa.sports@example.test',          'QA Sports Admin',     '9000000104', 'SPORTS_ADMIN',     'OTHER', NULL, NULL, 'Non-Resident', NULL),
            ('qa.healthcare@example.test',      'QA Healthcare Admin', '9000000105', 'HEALTHCARE_ADMIN', 'OTHER', NULL, NULL, 'Non-Resident', NULL),
            ('qa.partner@example.test',         'QA Service Provider', '9000000106', 'SERVICE_PROVIDER', 'OTHER', NULL, NULL, 'Non-Resident', NULL),
            ('qa.ops@example.test',             'QA Operations Guard', '9000000107', 'SECURITY_GUARD',   'OTHER', NULL, NULL, 'Non-Resident', 'Staff'),
            ('qa.workforce@example.test',       'QA Workforce HR',     '9000000108', 'HR_ADMIN',         'OTHER', NULL, NULL, 'Non-Resident', 'Staff'),
            ('qa.edu.admin@example.test',       'QA Education Admin',  '9000000109', 'EDUCATION_ADMIN',  'OTHER', NULL, NULL, 'Non-Resident', 'Staff'),
            ('qa.edu.principal@example.test',   'QA Principal',        '9000000110', 'PRINCIPAL',        'OTHER', NULL, NULL, 'Non-Resident', 'Staff'),
            ('qa.edu.teacher@example.test',     'QA Teacher',          '9000000111', 'TEACHER',          'OTHER', NULL, NULL, 'Non-Resident', 'Staff'),
            ('qa.edu.parent@example.test',      'QA Parent',           '9000000112', 'PARENT',           'OTHER', 'B', '201', 'Resident',     'Owner'),
            ('qa.edu.student@example.test',     'QA Student',          '9000000113', 'STUDENT',          'OTHER', 'B', '201', 'Resident',     'Owner')
        ) AS u(email, full_name, phone, primary_role, gender, block, flat_no, resident_type, occupancy_status)
    LOOP
        SELECT id INTO v_role_id
          FROM roles
         WHERE UPPER(name) = v_rec.primary_role
           AND community_id IS NULL
         ORDER BY id
         LIMIT 1;

        SELECT id INTO v_user_id
          FROM app_user
         WHERE LOWER(email) = LOWER(v_rec.email)
         LIMIT 1;

        IF v_user_id IS NULL THEN
            -- Guard against phone collisions with pre-existing users.
            IF EXISTS (SELECT 1 FROM app_user WHERE phone = v_rec.phone) THEN
                RAISE EXCEPTION
                    'Phone % already belongs to a different account; update phone in script before re-running.', v_rec.phone;
            END IF;

            INSERT INTO app_user (
                full_name,
                email,
                phone,
                password_hash,
                date_of_birth,
                gender,
                role,
                role_id,
                role_community_id,
                kyc_status,
                flat_no,
                block,
                resident_type,
                occupancy_status,
                community_id,
                is_active,
                notify_email,
                notify_sms,
                notify_whatsapp,
                notify_push,
                failed_login_attempts,
                created_at,
                updated_at
            ) VALUES (
                v_rec.full_name,
                v_rec.email,
                v_rec.phone,
                v_password_hash,
                DATE '1990-01-01',
                v_rec.gender,
                v_rec.primary_role || ',USER',
                v_role_id,
                v_community_id,
                'VERIFIED',
                v_rec.flat_no,
                v_rec.block,
                v_rec.resident_type,
                v_rec.occupancy_status,
                v_community_id,
                TRUE,
                TRUE,
                FALSE,
                FALSE,
                TRUE,
                0,
                v_now,
                v_now
            )
            RETURNING id INTO v_user_id;
        END IF;

        -- Sync app_user_roles (primary portal role + USER baseline role).
        INSERT INTO app_user_roles (user_id, role_id)
        VALUES (v_user_id, v_role_id)
        ON CONFLICT (user_id, role_id) DO NOTHING;

        IF v_user_role_id IS NOT NULL THEN
            INSERT INTO app_user_roles (user_id, role_id)
            VALUES (v_user_id, v_user_role_id)
            ON CONFLICT (user_id, role_id) DO NOTHING;
        END IF;

        -- Sync user_society_role (idempotent without relying on inline unique constraint).
        IF NOT EXISTS (
            SELECT 1
              FROM user_society_role
             WHERE user_id = v_user_id
               AND community_id = v_community_id
               AND role_type = v_rec.primary_role
        ) THEN
            INSERT INTO user_society_role (
                user_id,
                community_id,
                role_type,
                flat_no,
                is_primary,
                active,
                notes,
                created_at,
                updated_at
            ) VALUES (
                v_user_id,
                v_community_id,
                v_rec.primary_role,
                v_rec.flat_no,
                TRUE,
                TRUE,
                'DEV QA portal test account',
                v_now,
                v_now
            );
        END IF;
    END LOOP;

    -- 6. Optional: if an HR organization already exists for the target community,
    --    link qa.workforce@example.test as an ACTIVE HR_ADMIN employee so Workforce
    --    Portal screens load populated organisation context immediately.
    SELECT id INTO v_user_id
      FROM app_user
     WHERE LOWER(email) = 'qa.workforce@example.test'
     LIMIT 1;

    SELECT id INTO v_hr_org_id
      FROM hr_organizations
     WHERE community_id = v_community_id
     ORDER BY id
     LIMIT 1;

    IF v_user_id IS NOT NULL AND v_hr_org_id IS NOT NULL THEN
        SELECT id INTO v_hr_emp_id
          FROM hr_employees
         WHERE organization_id = v_hr_org_id
           AND mana_user_id = v_user_id
         LIMIT 1;

        IF v_hr_emp_id IS NULL THEN
            INSERT INTO hr_employees (
                organization_id,
                mana_user_id,
                employee_code,
                first_name,
                last_name,
                work_email,
                phone,
                employment_type,
                employment_status,
                joining_date
            ) VALUES (
                v_hr_org_id,
                v_user_id,
                'QA-HR-001',
                'QA',
                'Workforce HR',
                'qa.workforce@example.test',
                '9000000108',
                'FULL_TIME',
                'ACTIVE',
                CURRENT_DATE
            )
            ON CONFLICT (organization_id, mana_user_id) DO NOTHING
            RETURNING id INTO v_hr_emp_id;
        END IF;

        IF v_hr_emp_id IS NOT NULL THEN
            INSERT INTO hr_employee_roles (organization_id, employee_id, role, is_active)
            VALUES (v_hr_org_id, v_hr_emp_id, 'HR_ADMIN', TRUE)
            ON CONFLICT (organization_id, employee_id, role) DO NOTHING;
        END IF;
    END IF;

    RAISE NOTICE 'Seeded/synced 13 DEV QA portal accounts in community_id=% (invite_code=%).',
        v_community_id, v_invite_code;
END;
$$;

COMMIT;

-- Verification query (run after commit):
SELECT id, email, full_name, role, kyc_status, is_active, community_id
  FROM manacommunity.app_user
 WHERE email LIKE 'qa.%@example.test'
 ORDER BY id;
