-- V698: Optional explicit target team count on sports_event
ALTER TABLE manacommunity.sports_event
    ADD COLUMN IF NOT EXISTS required_teams INTEGER;
