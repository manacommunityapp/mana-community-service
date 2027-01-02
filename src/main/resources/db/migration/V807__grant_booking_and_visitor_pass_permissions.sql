-- Give existing communities the booking and visitor pass permissions that new communities already get.
--
-- A community's roles are copied from PermissionConstants once, when it is created, and the saved copy then
-- replaces the built-in list. These permissions joined the built-in list later (bookings in October 2026, visitor
-- passes in November 2026), so older communities never received them: residents could not open Bookings or create
-- a visitor pass, and administrators could not add a facility.
--
-- Each grant needs an older permission for the same feature to be saved on the role already. That keeps two cases
-- safe:
--   * a role with nothing saved falls back to the built-in list, and a single saved row would replace that list;
--   * a community that took the feature away from a role does not get it back.
-- Personal permission lists (rows with a user_id) are not changed.
INSERT INTO manacommunity.role_permissions (role, role_id, permission_key, user_id)
SELECT r.name, r.id, g.permission_key, NULL
FROM manacommunity.roles r
JOIN (VALUES
    ('USER',            'View Resource Booking',      'View Amenities'),
    ('USER',            'Create Visitor Pass',        'View Visitors'),
    ('MEMBER',          'View Resource Booking',      'View Amenities'),
    ('MEMBER',          'Create Visitor Pass',        'View Visitors'),

    ('ADMIN',           'View Resource Booking',      'Manage Amenities'),
    ('ADMIN',           'Manage Resources',           'Manage Amenities'),
    ('ADMIN',           'Manage Resource Categories', 'Manage Amenities'),
    ('ADMIN',           'Manage Booking Rules',       'Manage Amenities'),
    ('ADMIN',           'Manage Pricing',             'Manage Amenities'),
    ('ADMIN',           'Manage Maintenance',         'Manage Amenities'),
    ('ADMIN',           'Approve Bookings',           'Manage Amenities'),
    ('ADMIN',           'View Booking Analytics',     'Manage Amenities'),
    ('ADMIN',           'Manage Coupons',             'Manage Amenities'),
    ('ADMIN',           'Manage Workflows',           'Manage Amenities'),

    ('COMMUNITY_ADMIN', 'View Resource Booking',      'Manage Amenities'),
    ('COMMUNITY_ADMIN', 'Manage Resources',           'Manage Amenities'),
    ('COMMUNITY_ADMIN', 'Manage Resource Categories', 'Manage Amenities'),
    ('COMMUNITY_ADMIN', 'Manage Booking Rules',       'Manage Amenities'),
    ('COMMUNITY_ADMIN', 'Manage Pricing',             'Manage Amenities'),
    ('COMMUNITY_ADMIN', 'Manage Maintenance',         'Manage Amenities'),
    ('COMMUNITY_ADMIN', 'Approve Bookings',           'Manage Amenities'),
    ('COMMUNITY_ADMIN', 'View Booking Analytics',     'Manage Amenities'),
    ('COMMUNITY_ADMIN', 'Manage Coupons',             'Manage Amenities'),
    ('COMMUNITY_ADMIN', 'Manage Workflows',           'Manage Amenities'),

    ('BOOKINGS_ADMIN',  'View Resource Booking',      'Manage Amenities'),
    ('BOOKINGS_ADMIN',  'Manage Resources',           'Manage Amenities'),
    ('BOOKINGS_ADMIN',  'Manage Resource Categories', 'Manage Amenities'),
    ('BOOKINGS_ADMIN',  'Manage Booking Rules',       'Manage Amenities'),
    ('BOOKINGS_ADMIN',  'Manage Pricing',             'Manage Amenities'),
    ('BOOKINGS_ADMIN',  'Manage Maintenance',         'Manage Amenities'),
    ('BOOKINGS_ADMIN',  'Approve Bookings',           'Manage Amenities'),
    ('BOOKINGS_ADMIN',  'View Booking Analytics',     'Manage Amenities'),
    ('BOOKINGS_ADMIN',  'Manage Coupons',             'Manage Amenities'),
    ('BOOKINGS_ADMIN',  'Manage Workflows',           'Manage Amenities')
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
