-- Canonical v2 Module Catalog: formalize standalone & separated community modules
-- while preserving prior enablement behavior from legacy parent modules.

INSERT INTO community_module (community_id, module_key, module_label, is_enabled, sort_order, created_at, updated_at)
SELECT c.id,
       v.module_key,
       v.module_label,
       COALESCE((
           SELECT BOOL_OR(existing.is_enabled)
           FROM community_module existing
           WHERE existing.community_id = c.id
             AND existing.module_key = ANY(v.inherit_from)
       ), FALSE),
       v.sort_order,
       NOW(),
       NOW()
FROM community c
CROSS JOIN (
    VALUES
        ('COMMUNITY_PINS',    'Community Pins',                    2,  ARRAY['COMMUNITY_PINS', 'COMMUNITY_FEED']),
        ('GOVERNANCE',        'Governance & AGM',                  5,  ARRAY['GOVERNANCE', 'COMMUNITY_MGMT']),
        ('GUARDS',            'Guards & Patrol Ops',               7,  ARRAY['GUARDS', 'VISITORS']),
        ('PARKING',           'Parking, ANPR & EV',                8,  ARRAY['PARKING', 'PARKING_MGMT', 'VISITORS']),
        ('SAFETY',            'Safety & Command Center',           9,  ARRAY['SAFETY', 'VISITORS']),
        ('CLUBHOUSE_POS',     'Clubhouse POS',                    12,  ARRAY['CLUBHOUSE_POS', 'BOOKINGS', 'ADMIN_HUB']),
        ('IOT_MGMT',          'IoT & Smart Metering',             15,  ARRAY['IOT_MGMT', 'COMMUNITY_MGMT']),
        ('BUILDER_HANDOVER',  'Builder Handover',                 17,  ARRAY['BUILDER_HANDOVER', 'COMMUNITY_MGMT', 'ADMIN_HUB']),
        ('PAYMENTS',          'Mana Pay & BBPS',                  19,  ARRAY['PAYMENTS', 'MANA_PAY', 'FINANCE_MGMT']),
        ('PERSONAL_FINANCE',  'Personal Finance & Wealth',        20,  ARRAY['PERSONAL_FINANCE', 'FINANCE_MGMT']),
        ('SOCIAL_CIRCLES',    'Social Circles & Kitty Party',     24,  ARRAY['SOCIAL_CIRCLES', 'KITTY_PARTY', 'SOCIAL', 'EVENTS', 'COMMUNITY_FEED']),
        ('MANAKIT_TOOLS',     'ManaKit Tools',                    29,  ARRAY['MANAKIT_TOOLS', 'MANAKIT', 'MKIT', 'ADMIN_HUB']),
        ('COMMUNITY_OFFERS',  'Mana Deals & AdTech',              34,  ARRAY['COMMUNITY_OFFERS', 'DEALS', 'ADTECH', 'COMMERCE', 'MARKETPLACE']),
        ('HOME_SERVICES',     'Home Services, Pets & Vehicle Care', 38, ARRAY['HOME_SERVICES', 'DAILY_HELP', 'PETS', 'VEHICLE_CARE', 'SERVICE_PLATFORM']),
        ('EDUCATION',         'Education Institution ERP',        40,  ARRAY['EDUCATION']),
        ('HEALTH',            'Health, Wellness & HealthGuard',   41,  ARRAY['HEALTH', 'HEALTHCARE', 'WELLNESS', 'HEALTHGUARD', 'WELLNESS_BASKET']),
        ('CPOS',              'Property OS & CRM',                42,  ARRAY['CPOS']),
        ('HRM',               'Workforce HRM & Payroll',          43,  ARRAY['HRM', 'ADMIN_HUB'])
) AS v(module_key, module_label, sort_order, inherit_from)
ON CONFLICT (community_id, module_key) DO NOTHING;
