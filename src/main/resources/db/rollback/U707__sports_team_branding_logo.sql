-- U707: Rollback for V707__sports_team_branding_logo.sql

ALTER TABLE manacommunity.sports_event_registration
    DROP COLUMN IF EXISTS team_logo_emoji,
    DROP COLUMN IF EXISTS team_logo_url;

ALTER TABLE manacommunity.sports_auction_team
    DROP COLUMN IF EXISTS logo_emoji,
    DROP COLUMN IF EXISTS logo_url;
