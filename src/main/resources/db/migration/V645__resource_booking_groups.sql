ALTER TABLE resource
    ADD COLUMN IF NOT EXISTS booking_group_key VARCHAR(100);

CREATE INDEX IF NOT EXISTS idx_resource_community_booking_group
    ON resource (community_id, booking_group_key)
    WHERE booking_group_key IS NOT NULL AND deleted = FALSE;
