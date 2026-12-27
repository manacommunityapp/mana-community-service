-- Appoint an HR_ADMIN for every existing HR organisation that does not currently
-- have an active working HR administrator.
--
-- Priority per organisation:
--   1. Existing working employee (ACTIVE or ON_NOTICE) who is an active society/system admin
--      for the organisation's community (or community creator).
--   2. Existing working employee who already holds an active HR_MANAGER role.
--   3. Earliest existing working employee in the organisation.
--   4. If the organisation has no working employees at all, appoint an active society admin
--      from app_user (creating an hr_employees record for them when needed).
DO $$
DECLARE
    v_org           RECORD;
    v_emp_id        BIGINT;
    v_user          RECORD;
    v_emp_num       BIGINT;
    v_emp_code      VARCHAR(50);
    v_full_name     TEXT;
    v_first_name    VARCHAR(100);
    v_last_name     VARCHAR(100);
BEGIN
    FOR v_org IN
        SELECT o.id, o.community_id
        FROM hr_organizations o
        WHERE NOT EXISTS (
            SELECT 1
            FROM hr_employee_roles r
            JOIN hr_employees e ON e.id = r.employee_id
            WHERE r.organization_id = o.id
              AND r.role = 'HR_ADMIN'
              AND COALESCE(r.is_active, TRUE) = TRUE
              AND e.employment_status IN ('ACTIVE', 'ON_NOTICE')
        )
        ORDER BY o.id
    LOOP
        v_emp_id := NULL;

        -- 1-3. Prefer an existing working employee of the organisation.
        SELECT e.id
        INTO v_emp_id
        FROM hr_employees e
        LEFT JOIN app_user u ON u.id = e.mana_user_id
        LEFT JOIN community c ON c.id = v_org.community_id
        WHERE e.organization_id = v_org.id
          AND e.employment_status IN ('ACTIVE', 'ON_NOTICE')
        ORDER BY
            CASE
                WHEN COALESCE(u.is_active, FALSE) = TRUE AND (
                    u.id = c.created_by
                    OR (
                        (u.role_community_id IS NULL OR u.role_community_id = v_org.community_id)
                        AND EXISTS (
                            SELECT 1
                            FROM regexp_split_to_table(UPPER(COALESCE(u.role, '')), ',') AS tok(name)
                            WHERE BTRIM(tok.name) IN ('COMMUNITY_ADMIN', 'SOCIETY_ADMIN', 'ADMIN', 'ROLE_ADMIN', 'SUPER_ADMIN', 'ROLE_SUPER_ADMIN')
                        )
                    )
                    OR EXISTS (
                        SELECT 1
                        FROM app_user_roles aur
                        JOIN roles ro ON ro.id = aur.role_id
                        WHERE aur.user_id = u.id
                          AND (ro.community_id IS NULL OR ro.community_id = v_org.community_id)
                          AND UPPER(ro.name) IN ('COMMUNITY_ADMIN', 'SOCIETY_ADMIN', 'ADMIN', 'SUPER_ADMIN')
                    )
                ) THEN 0
                WHEN EXISTS (
                    SELECT 1
                    FROM hr_employee_roles mgr
                    WHERE mgr.organization_id = v_org.id
                      AND mgr.employee_id = e.id
                      AND mgr.role = 'HR_MANAGER'
                      AND COALESCE(mgr.is_active, TRUE) = TRUE
                ) THEN 1
                ELSE 2
            END,
            e.id ASC
        LIMIT 1;

        -- 4. No working employees yet: onboard an active society admin from app_user.
        IF v_emp_id IS NULL AND v_org.community_id IS NOT NULL THEN
            SELECT u.id, u.full_name
            INTO v_user
            FROM app_user u
            LEFT JOIN community c ON c.id = v_org.community_id
            WHERE u.is_active = TRUE
              AND (u.community_id = v_org.community_id OR u.role_community_id = v_org.community_id OR u.id = c.created_by)
              AND NOT EXISTS (
                  SELECT 1
                  FROM hr_employees e2
                  WHERE e2.organization_id = v_org.id
                    AND e2.mana_user_id = u.id
              )
              AND (
                  u.id = c.created_by
                  OR EXISTS (
                      SELECT 1
                      FROM regexp_split_to_table(UPPER(COALESCE(u.role, '')), ',') AS tok(name)
                      WHERE BTRIM(tok.name) IN ('COMMUNITY_ADMIN', 'SOCIETY_ADMIN', 'ADMIN', 'ROLE_ADMIN', 'SUPER_ADMIN', 'ROLE_SUPER_ADMIN')
                  )
                  OR EXISTS (
                      SELECT 1
                      FROM app_user_roles aur
                      JOIN roles ro ON ro.id = aur.role_id
                      WHERE aur.user_id = u.id
                        AND (ro.community_id IS NULL OR ro.community_id = v_org.community_id)
                        AND UPPER(ro.name) IN ('COMMUNITY_ADMIN', 'SOCIETY_ADMIN', 'ADMIN', 'SUPER_ADMIN')
                  )
              )
            ORDER BY
                CASE
                    WHEN EXISTS (
                        SELECT 1
                        FROM app_user_roles aur
                        JOIN roles ro ON ro.id = aur.role_id
                        WHERE aur.user_id = u.id
                          AND ro.community_id = v_org.community_id
                          AND UPPER(ro.name) IN ('COMMUNITY_ADMIN', 'SOCIETY_ADMIN', 'ADMIN')
                    ) OR (
                        (u.role_community_id IS NULL OR u.role_community_id = v_org.community_id)
                        AND EXISTS (
                            SELECT 1
                            FROM regexp_split_to_table(UPPER(COALESCE(u.role, '')), ',') AS tok(name)
                            WHERE BTRIM(tok.name) IN ('COMMUNITY_ADMIN', 'SOCIETY_ADMIN', 'ADMIN', 'ROLE_ADMIN')
                        )
                    ) THEN 0
                    WHEN u.id = c.created_by THEN 1
                    ELSE 2
                END,
                u.id ASC
            LIMIT 1;

            IF v_user.id IS NOT NULL THEN
                SELECT COUNT(*) + 1 INTO v_emp_num
                FROM hr_employees
                WHERE organization_id = v_org.id;

                LOOP
                    v_emp_code := 'EMP-' || LPAD(v_emp_num::TEXT, 4, '0');
                    EXIT WHEN NOT EXISTS (
                        SELECT 1 FROM hr_employees
                        WHERE organization_id = v_org.id AND employee_code = v_emp_code
                    );
                    v_emp_num := v_emp_num + 1;
                END LOOP;

                v_full_name := NULLIF(BTRIM(COALESCE(v_user.full_name, '')), '');
                IF v_full_name IS NULL THEN
                    v_first_name := 'HR';
                    v_last_name := 'admin';
                ELSE
                    v_first_name := LEFT(SPLIT_PART(v_full_name, ' ', 1), 100);
                    v_last_name := NULLIF(LEFT(BTRIM(SUBSTRING(v_full_name FROM LENGTH(SPLIT_PART(v_full_name, ' ', 1)) + 1)), 100), '');
                END IF;

                INSERT INTO hr_employees (
                    organization_id, mana_user_id, employee_code, first_name, last_name,
                    employment_type, employment_status, joining_date, tax_regime, pf_applicable,
                    created_at, updated_at
                ) VALUES (
                    v_org.id, v_user.id, v_emp_code, v_first_name, v_last_name,
                    'FULL_TIME', 'ACTIVE', CURRENT_DATE, 'NEW', TRUE,
                    NOW(), NOW()
                )
                RETURNING id INTO v_emp_id;
            END IF;
        END IF;

        IF v_emp_id IS NOT NULL THEN
            INSERT INTO hr_employee_roles (
                organization_id, employee_id, role, granted_by, granted_at, is_active
            ) VALUES (
                v_org.id, v_emp_id, 'HR_ADMIN', NULL, CURRENT_TIMESTAMP, TRUE
            )
            ON CONFLICT (organization_id, employee_id, role)
            DO UPDATE SET is_active = TRUE, granted_at = CURRENT_TIMESTAMP;
        END IF;
    END LOOP;
END $$;
