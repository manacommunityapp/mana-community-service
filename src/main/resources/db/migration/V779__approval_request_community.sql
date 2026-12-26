-- Approval requests belong to a society, so its approvers see and decide only their own.
ALTER TABLE cfbos_approval_request ADD COLUMN IF NOT EXISTS community_id BIGINT;
CREATE INDEX IF NOT EXISTS idx_cfbos_approval_request_community_status
    ON cfbos_approval_request (community_id, status);
