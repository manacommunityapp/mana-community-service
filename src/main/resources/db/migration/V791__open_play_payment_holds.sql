-- V791: Add payment reservation hold columns to manacommunity.open_play_participant
-- matching Liquibase 202612280700-open-play-payment-holds.yaml
ALTER TABLE IF EXISTS manacommunity.open_play_participant
    ADD COLUMN IF NOT EXISTS hold_expires_at  TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS payment_order_id BIGINT;

CREATE INDEX IF NOT EXISTS idx_opp_hold_expires
    ON manacommunity.open_play_participant (status, hold_expires_at);
