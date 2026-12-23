-- Mana Fresh: a subscription delivery skipped for low wallet balance or no stock used to be
-- logged only. Keep the last skip on the subscription so the app can show it.
ALTER TABLE fresh_subscription
    ADD COLUMN IF NOT EXISTS last_skipped_on DATE,
    ADD COLUMN IF NOT EXISTS last_skip_reason VARCHAR(40);
