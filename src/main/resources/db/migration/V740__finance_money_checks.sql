-- Society finance: who created and who approved a vendor bill (so the same person cannot
-- do both), and how much has been received on a finance invoice (so a part payment does
-- not mark it paid).
ALTER TABLE society_vendor_bill
    ADD COLUMN IF NOT EXISTS created_by_user_id BIGINT,
    ADD COLUMN IF NOT EXISTS approved_by_user_id BIGINT;

ALTER TABLE finance_invoice
    ADD COLUMN IF NOT EXISTS paid_amount NUMERIC(14,2) NOT NULL DEFAULT 0;

-- Invoices already marked paid were paid in full.
UPDATE finance_invoice
   SET paid_amount = COALESCE(grand_total, 0)
 WHERE UPPER(status) = 'PAID';
