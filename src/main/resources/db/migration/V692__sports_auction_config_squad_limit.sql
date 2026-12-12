-- Players every team must have before any team may buy more. NULL (or 0) means no limit.
ALTER TABLE sports_auction_config
    ADD COLUMN IF NOT EXISTS squad_limit INTEGER;
