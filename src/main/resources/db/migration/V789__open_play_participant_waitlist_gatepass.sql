-- V789: Add waitlist and gate pass columns to manacommunity.open_play_participant
-- to match OpenPlayParticipant entity and Liquibase 202612280600-open-play-waitlist-gatepass.yaml
ALTER TABLE IF EXISTS manacommunity.open_play_participant
    ADD COLUMN IF NOT EXISTS status               VARCHAR(24) NOT NULL DEFAULT 'JOINED',
    ADD COLUMN IF NOT EXISTS is_external          BOOLEAN     NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS waitlist_position    INTEGER,
    ADD COLUMN IF NOT EXISTS gate_pass_code       VARCHAR(48),
    ADD COLUMN IF NOT EXISTS gate_pass_expires_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_opp_session_status_pos
    ON manacommunity.open_play_participant (session_id, status, waitlist_position);

CREATE UNIQUE INDEX IF NOT EXISTS uq_opp_gate_pass_code
    ON manacommunity.open_play_participant (gate_pass_code)
    WHERE gate_pass_code IS NOT NULL;
