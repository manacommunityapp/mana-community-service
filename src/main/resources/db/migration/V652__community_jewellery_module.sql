-- Register Jewellery as a standalone community module.
-- Preserve the previous visibility rule: Jewellery was available when either
-- Community Commerce or Marketplace was enabled for that community.
INSERT INTO community_module (community_id, module_key, module_label, is_enabled, sort_order, created_at, updated_at)
SELECT c.id,
       'JEWELLERY',
       'Jewellery & Try-On',
       COALESCE((
           SELECT BOOL_OR(existing.is_enabled)
           FROM community_module existing
           WHERE existing.community_id = c.id
             AND existing.module_key IN ('COMMERCE', 'MARKETPLACE')
       ), FALSE),
       26,
       NOW(),
       NOW()
FROM community c
ON CONFLICT (community_id, module_key) DO NOTHING;
