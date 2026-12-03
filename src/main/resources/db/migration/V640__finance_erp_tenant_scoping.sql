-- =============================================================================
-- V640__finance_erp_tenant_scoping.sql
-- Adds nullable community_id + indexes to all Vyapar / Finance CRUD tables
-- (and Envers audit tables for audited entities) so multi-tenant isolation
-- matches FinanceInvoice (V502).
-- =============================================================================

ALTER TABLE IF EXISTS finance_credit_note ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_credit_note_community ON finance_credit_note (community_id);

ALTER TABLE IF EXISTS finance_debit_note ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_debit_note_community ON finance_debit_note (community_id);

ALTER TABLE IF EXISTS finance_purchase ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_purchase_community ON finance_purchase (community_id);
ALTER TABLE IF EXISTS finance_purchase_aud ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_purchase_aud_community ON finance_purchase_aud (community_id);

ALTER TABLE IF EXISTS finance_purchase_order ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_purchase_order_community ON finance_purchase_order (community_id);

ALTER TABLE IF EXISTS finance_business_expense ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_business_expense_community ON finance_business_expense (community_id);

ALTER TABLE IF EXISTS finance_estimate ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_estimate_community ON finance_estimate (community_id);

ALTER TABLE IF EXISTS finance_sales_order ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_sales_order_community ON finance_sales_order (community_id);

ALTER TABLE IF EXISTS finance_documents ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_documents_community ON finance_documents (community_id);

ALTER TABLE IF EXISTS finance_vendors ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_vendors_community ON finance_vendors (community_id);

ALTER TABLE IF EXISTS finance_vendor_payments ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_vendor_payments_community ON finance_vendor_payments (community_id);

ALTER TABLE IF EXISTS finance_receipts ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_receipts_community ON finance_receipts (community_id);
ALTER TABLE IF EXISTS finance_receipts_aud ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_finance_receipts_aud_community ON finance_receipts_aud (community_id);

ALTER TABLE IF EXISTS ledger_customers ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_ledger_customers_community ON ledger_customers (community_id);
