ALTER TABLE sports_auction_team
    ADD COLUMN IF NOT EXISTS rtm_cards_remaining INTEGER NOT NULL DEFAULT 2;
