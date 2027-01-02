-- Two more roles whose saved copies miss permissions that the built-in list has (see V807):
--   * MEMBER: V643 granted 'Create Ticket' to roles owned by a community and left out the shared role. Communities
--     that use the shared role have members who cannot raise a helpdesk ticket.
--   * SPORTS_ADMIN: sports analytics, karate classes and fan picks were added after the role was saved.
--
-- As in V807, a grant needs the matching older permission on the role. A role with nothing saved is skipped, because
-- one saved row would replace its built-in or shared list. Personal permission lists are not changed.
INSERT INTO manacommunity.role_permissions (role, role_id, permission_key, user_id)
SELECT r.name, r.id, g.permission_key, NULL
FROM manacommunity.roles r
JOIN (VALUES
    ('MEMBER',       'Create Ticket',                'View Tickets'),

    ('SPORTS_ADMIN', 'View Sports Analytics',        'View Sports Main'),
    ('SPORTS_ADMIN', 'Create/Edit Sports Analytics', 'Create/Edit Sports Main'),
    ('SPORTS_ADMIN', 'Delete Sports Analytics',      'Delete Sports Main'),
    ('SPORTS_ADMIN', 'View Karate Classes',          'View Sports Main'),
    ('SPORTS_ADMIN', 'Create/Edit Karate Classes',   'Create/Edit Sports Main'),
    ('SPORTS_ADMIN', 'Delete Karate Classes',        'Delete Sports Main'),
    ('SPORTS_ADMIN', 'View Fan Picks',               'View Sports Main'),
    ('SPORTS_ADMIN', 'Manage Fan Picks',             'Create/Edit Sports Main')
) AS g(role_name, permission_key, needs)
    ON UPPER(r.name) = g.role_name
WHERE EXISTS (
    SELECT 1
    FROM manacommunity.role_permissions held
    WHERE held.role_id = r.id
      AND held.permission_key = g.needs
      AND held.user_id IS NULL
)
  AND NOT EXISTS (
    SELECT 1
    FROM manacommunity.role_permissions rp
    WHERE rp.role_id = r.id
      AND rp.permission_key = g.permission_key
      AND rp.user_id IS NULL
);
