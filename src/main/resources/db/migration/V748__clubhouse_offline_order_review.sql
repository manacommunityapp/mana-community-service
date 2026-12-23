-- Clubhouse offline sync: orders over the offline cap are held for an admin to approve or void
-- instead of being charged. Record who decided and why.
ALTER TABLE clubhouse.pos_orders
    ADD COLUMN IF NOT EXISTS reviewed_by BIGINT,
    ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS review_note VARCHAR(500);

CREATE INDEX IF NOT EXISTS idx_clubhouse_pos_order_held
    ON clubhouse.pos_orders (society_id, ordered_at DESC)
    WHERE status = 'HELD_FOR_REVIEW';
