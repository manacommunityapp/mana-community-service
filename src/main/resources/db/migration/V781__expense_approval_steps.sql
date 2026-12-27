-- Each society can set who approves its expenses, and in which order.
-- A workflow without a society applies to every society that has not set its own.
ALTER TABLE cfbos_approval_workflow ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_cfbos_approval_workflow_active
    ON cfbos_approval_workflow (entity_type, community_id, is_active);
-- As long as a role's name can be.
ALTER TABLE cfbos_approval_step ALTER COLUMN approver_role TYPE VARCHAR(255);

-- The approval an expense goes through. Empty for expenses recorded while the society had no steps.
ALTER TABLE expense ADD COLUMN IF NOT EXISTS approval_request_id BIGINT;
ALTER TABLE finance_business_expense ADD COLUMN IF NOT EXISTS approval_request_id BIGINT;
-- Paid or Unpaid, kept until the expense is approved and takes that status.
ALTER TABLE finance_business_expense ADD COLUMN IF NOT EXISTS status_once_approved VARCHAR(30);
