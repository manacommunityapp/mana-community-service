-- U704: Rollback for V704__comm_admin_governance.sql

DROP TABLE IF EXISTS manacommunity.comm_announcement_ack;

ALTER TABLE manacommunity.comm_conversation_member
    DROP COLUMN IF EXISTS approval_status;

DROP INDEX IF EXISTS manacommunity.idx_comm_conv_approval;

ALTER TABLE manacommunity.comm_conversation
    DROP COLUMN IF EXISTS category,
    DROP COLUMN IF EXISTS visibility,
    DROP COLUMN IF EXISTS requires_approval,
    DROP COLUMN IF EXISTS reviewed_at,
    DROP COLUMN IF EXISTS reviewed_by,
    DROP COLUMN IF EXISTS approval_status;
