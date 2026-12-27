-- Grant 'Manage Worker' permission to manager and administrator roles so they retain access
-- to the Service Provider portal (partners.dev.manacommunityhub.com) after default resident
-- view permissions were excluded from portal entry in mana-auth-sdk.
INSERT INTO manacommunity.role_permissions (role, role_id, permission_key, user_id)
SELECT r.name, r.id, 'Manage Worker', NULL
FROM manacommunity.roles r
WHERE UPPER(r.name) IN (
    'SUPER_ADMIN', 'ADMIN', 'COMMUNITY_ADMIN', 'SOCIETY_ADMIN',
    'ESTATE_MANAGER', 'FACILITY_MANAGER', 'FACILITY_ADMIN', 'MANAGER'
)
  AND NOT EXISTS (
      SELECT 1
      FROM manacommunity.role_permissions rp
      WHERE rp.role_id = r.id
        AND rp.permission_key = 'Manage Worker'
        AND rp.user_id IS NULL
  );
