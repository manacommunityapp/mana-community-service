-- Grant 'Manage Finance' and 'Manage Treasury' permissions to society/finance administrators
-- (companion to V768 View Finance and V784 Manage Worker) so society admins & treasurers
-- can access tenant-scoped CFBOS invoices, expenses, cheques, and bank reconciliation APIs.
INSERT INTO manacommunity.role_permissions (role, role_id, permission_key, user_id)
SELECT r.name, r.id, perm.permission_key, NULL
FROM manacommunity.roles r
CROSS JOIN (VALUES ('Manage Finance'), ('Manage Treasury')) AS perm(permission_key)
WHERE UPPER(r.name) IN (
    'SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN', 'SOCIETY_ADMIN',
    'FINANCE_MGMT_ADMIN', 'TREASURER'
)
  AND NOT EXISTS (
      SELECT 1
      FROM manacommunity.role_permissions rp
      WHERE rp.role_id = r.id
        AND rp.permission_key = perm.permission_key
        AND rp.user_id IS NULL
  );
