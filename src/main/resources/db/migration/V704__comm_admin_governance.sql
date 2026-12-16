-- V704: Add communication admin governance, group discovery visibility/approval, and announcement acknowledgements.

ALTER TABLE manacommunity.comm_conversation
    ADD COLUMN IF NOT EXISTS approval_status VARCHAR(20) NOT NULL DEFAULT 'APPROVED',
    ADD COLUMN IF NOT EXISTS reviewed_by BIGINT REFERENCES manacommunity.app_user(id) ON DELETE SET NULL,
    ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS requires_approval BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS visibility VARCHAR(24) NOT NULL DEFAULT 'COMMUNITY_PUBLIC',
    ADD COLUMN IF NOT EXISTS category VARCHAR(48);

CREATE INDEX IF NOT EXISTS idx_comm_conv_approval
    ON manacommunity.comm_conversation (community_id, approval_status, is_active);

ALTER TABLE manacommunity.comm_conversation_member
    ADD COLUMN IF NOT EXISTS approval_status VARCHAR(20) NOT NULL DEFAULT 'APPROVED';

CREATE TABLE IF NOT EXISTS manacommunity.comm_announcement_ack (
    id              UUID PRIMARY KEY,
    conversation_id UUID NOT NULL REFERENCES manacommunity.comm_conversation(id) ON DELETE CASCADE,
    user_id         BIGINT NOT NULL REFERENCES manacommunity.app_user(id) ON DELETE CASCADE,
    acknowledged_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_comm_ann_ack UNIQUE (conversation_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_comm_ann_ack_conv
    ON manacommunity.comm_announcement_ack (conversation_id, acknowledged_at DESC);
