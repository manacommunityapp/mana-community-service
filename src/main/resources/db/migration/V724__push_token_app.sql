-- Which Mana app a push token belongs to, so a notification reaches the app that can open it.
-- Tokens registered before this have none and still receive everything.
ALTER TABLE IF EXISTS manacommunity.push_token
    ADD COLUMN IF NOT EXISTS app VARCHAR(20);
