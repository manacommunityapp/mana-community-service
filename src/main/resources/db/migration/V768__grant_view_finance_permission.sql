-- Grant 'View Finance' permission to existing finance, accountant, treasurer, and admin roles.
INSERT INTO manacommunity.role_permissions (role, role_id, permission_key, user_id)
SELECT r.name, r.id, 'View Finance', NULL
FROM manacommunity.roles r
WHERE UPPER(r.name) IN (
    'SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN',
    'FINANCE_MGMT_ADMIN', 'ACCOUNTANT', 'TREASURER', 'ADMIN_HUB_ADMIN'
)
  AND NOT EXISTS (
      SELECT 1
      FROM manacommunity.role_permissions rp
      WHERE rp.role_id = r.id
        AND rp.permission_key = 'View Finance'
        AND rp.user_id IS NULL
  );
