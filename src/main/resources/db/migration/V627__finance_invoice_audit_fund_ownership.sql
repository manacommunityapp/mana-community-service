-- Keep the Envers invoice snapshot table aligned with the ownership fields on
-- FinanceInvoice. Hibernate schema validation otherwise fails before the app starts.
ALTER TABLE manacommunity.finance_invoice_aud
    ADD COLUMN IF NOT EXISTS fund_owner_type VARCHAR(30) NOT NULL DEFAULT 'COMMUNITY',
    ADD COLUMN IF NOT EXISTS fund_owner_id BIGINT,
    ADD COLUMN IF NOT EXISTS related_entity_type VARCHAR(40),
    ADD COLUMN IF NOT EXISTS related_entity_id BIGINT;

-- These properties were introduced after historical revisions were recorded.
-- Seed their audit snapshots from the invoice where possible, then use the
-- community book as the safe fallback for older invoices.
UPDATE manacommunity.finance_invoice_aud fia
   SET fund_owner_type = COALESCE(fia.fund_owner_type, fi.fund_owner_type, 'COMMUNITY'),
       fund_owner_id = COALESCE(fia.fund_owner_id, fi.fund_owner_id, fia.community_id, fi.community_id),
       related_entity_type = COALESCE(fia.related_entity_type, fi.related_entity_type),
       related_entity_id = COALESCE(fia.related_entity_id, fi.related_entity_id)
  FROM manacommunity.finance_invoice fi
 WHERE fia.id = fi.id;

UPDATE manacommunity.finance_invoice_aud
   SET fund_owner_type = COALESCE(fund_owner_type, 'COMMUNITY'),
       fund_owner_id = COALESCE(fund_owner_id, community_id)
 WHERE fund_owner_type IS NULL OR fund_owner_id IS NULL;

ALTER TABLE manacommunity.finance_invoice_aud
    ALTER COLUMN fund_owner_type SET NOT NULL;
