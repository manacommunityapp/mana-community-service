-- Sports Engine Hardening:
-- 1. Scorer exclusive lease & monotonic fencing token on sports_tournament_match
-- 2. Auction team reserved_budget across pending settlements
-- 3. Idempotent command_id and delivery uniqueness indexes

ALTER TABLE manacommunity.sports_tournament_match
    ADD COLUMN IF NOT EXISTS scorer_user_id BIGINT,
    ADD COLUMN IF NOT EXISTS scorer_fencing_token BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS scorer_lease_expires_at TIMESTAMP;

ALTER TABLE manacommunity.sports_auction_team
    ADD COLUMN IF NOT EXISTS reserved_budget BIGINT NOT NULL DEFAULT 0;

ALTER TABLE manacommunity.sports_group_team_standing
    ADD COLUMN IF NOT EXISTS balls_for INT DEFAULT 0,
    ADD COLUMN IF NOT EXISTS balls_against INT DEFAULT 0;

CREATE UNIQUE INDEX IF NOT EXISTS uq_sports_match_ball_event_command_id
    ON manacommunity.sports_match_ball_event (command_id)
    WHERE command_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_sports_match_ball_event_active_delivery
    ON manacommunity.sports_match_ball_event (match_id, innings_number, delivery_number)
    WHERE is_undone = FALSE;

CREATE UNIQUE INDEX IF NOT EXISTS uq_sports_match_event_command_id
    ON manacommunity.sports_match_event (command_id)
    WHERE command_id IS NOT NULL;
