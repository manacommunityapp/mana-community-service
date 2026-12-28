-- V788: Add external-player columns to manacommunity.open_play_session to match OpenPlaySession entity
ALTER TABLE IF EXISTS manacommunity.open_play_session
    ADD COLUMN IF NOT EXISTS allow_external_players BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS max_external_players   INTEGER,
    ADD COLUMN IF NOT EXISTS entry_fee_inr          NUMERIC(10, 2);
