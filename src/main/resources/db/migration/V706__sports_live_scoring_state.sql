-- Which innings a live cricket match is in, and whether its scorer has paused it.
ALTER TABLE manacommunity.sports_tournament_match
    ADD COLUMN IF NOT EXISTS live_innings INTEGER;

ALTER TABLE manacommunity.sports_tournament_match
    ADD COLUMN IF NOT EXISTS scoring_paused BOOLEAN NOT NULL DEFAULT FALSE;
