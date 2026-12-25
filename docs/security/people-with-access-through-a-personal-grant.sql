-- READ-ONLY. Who could use a permission only because somebody else with the same role was granted it personally,
-- or because another society gave it to its own version of the role.
--
-- Before the role lookup was fixed (RolePermissionRepository.findPermissionKeysForRole) both kinds of row reached
-- everybody holding a role of that name, in every society. The people listed lose the permission with the fix.
-- Where they should keep it, grant it to them, or to the role in their society, before or right after deploying.
--
-- Left out: people with a personal grant of their own in the society their roles are held in (only their own grants
-- count) and administrators (they pass every permission check).
SET search_path TO manacommunity;

WITH held AS (
    -- Every role name a person holds: the comma-separated text, the single role record and the list of roles.
    SELECT u.id AS user_id, u.community_id, UPPER(TRIM(name)) AS role
    FROM app_user u CROSS JOIN LATERAL UNNEST(STRING_TO_ARRAY(u.role, ',')) AS name
    UNION
    SELECT u.id, u.community_id, UPPER(TRIM(r.name)) FROM app_user u JOIN roles r ON r.id = u.role_id
    UNION
    SELECT u.id, u.community_id, UPPER(TRIM(r.name))
    FROM app_user u JOIN app_user_roles ur ON ur.user_id = u.id JOIN roles r ON r.id = ur.role_id
), template AS (
    SELECT UPPER(TRIM(rp.role)) AS role, rp.permission_key, r.community_id
    FROM role_permissions rp LEFT JOIN roles r ON r.id = rp.role_id
    WHERE rp.user_id IS NULL
), entitled AS (
    -- What each person's roles really give them: the society's own settings, otherwise the global ones.
    SELECT h.user_id, t.permission_key
    FROM held h JOIN template t ON t.role = h.role
    WHERE t.community_id = h.community_id
       OR (t.community_id IS NULL AND NOT EXISTS (
            SELECT 1 FROM template own WHERE own.role = h.role AND own.community_id = h.community_id))
), leaked AS (
    SELECT h.user_id, h.role, rp.permission_key,
           CASE WHEN rp.user_id IS NOT NULL THEN 'personal grant of user ' || rp.user_id
                WHEN r.community_id IS NOT NULL THEN 'role settings of society ' || r.community_id
                ELSE 'global setting this society replaced' END AS came_from
    FROM held h
    JOIN role_permissions rp ON UPPER(TRIM(rp.role)) = h.role AND rp.user_id IS DISTINCT FROM h.user_id
    LEFT JOIN roles r ON r.id = rp.role_id
)
SELECT u.id AS user_id, u.full_name, u.community_id, l.role, l.permission_key,
       STRING_AGG(DISTINCT l.came_from, '; ' ORDER BY l.came_from) AS came_from
FROM leaked l
JOIN app_user u ON u.id = l.user_id
WHERE NOT EXISTS (SELECT 1 FROM entitled e WHERE e.user_id = l.user_id AND e.permission_key = l.permission_key)
  AND NOT EXISTS (SELECT 1 FROM held a WHERE a.user_id = l.user_id
                  AND a.role IN ('SUPER_ADMIN', 'ROLE_SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN'))
  AND NOT (EXISTS (SELECT 1 FROM role_permissions mine WHERE mine.user_id = l.user_id)
           AND COALESCE(u.role_community_id, u.community_id) IS NOT DISTINCT FROM u.community_id)
GROUP BY u.id, u.full_name, u.community_id, l.role, l.permission_key
ORDER BY u.community_id, l.permission_key, u.id;
