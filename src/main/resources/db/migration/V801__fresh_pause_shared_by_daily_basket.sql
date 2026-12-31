-- fresh_subscription_pause is shared by Fresh subscriptions (subscription_id, pause_to) and
-- the daily basket (basket_id, pause_until). Neither fills in the other's columns, so the
-- subscription's own columns can no longer be required. Each row must still belong to one of them.
ALTER TABLE fresh_subscription_pause ALTER COLUMN subscription_id DROP NOT NULL;
ALTER TABLE fresh_subscription_pause ALTER COLUMN pause_to DROP NOT NULL;

ALTER TABLE fresh_subscription_pause DROP CONSTRAINT IF EXISTS chk_fsubp_owner;
ALTER TABLE fresh_subscription_pause ADD CONSTRAINT chk_fsubp_owner CHECK (
    (subscription_id IS NOT NULL AND pause_to IS NOT NULL)
    OR (basket_id IS NOT NULL AND pause_until IS NOT NULL)
) NOT VALID;
