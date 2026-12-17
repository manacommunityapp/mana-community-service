-- V707: Add logo_url and logo_emoji to sports_auction_team and team_logo_url / team_logo_emoji to sports_event_registration.

ALTER TABLE manacommunity.sports_auction_team
    ADD COLUMN IF NOT EXISTS logo_url TEXT,
    ADD COLUMN IF NOT EXISTS logo_emoji VARCHAR(16);

ALTER TABLE manacommunity.sports_event_registration
    ADD COLUMN IF NOT EXISTS team_logo_url TEXT,
    ADD COLUMN IF NOT EXISTS team_logo_emoji VARCHAR(16);
