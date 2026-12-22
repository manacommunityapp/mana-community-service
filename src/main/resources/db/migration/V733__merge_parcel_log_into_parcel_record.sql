-- One parcel system. Gate parcels (parcel_record, Mana Gate) and office parcels (parcel_log, web
-- admin) were two tables under /api/parcels, so residents and guards each saw only part of the
-- deliveries. The office endpoints now read and write parcel_record; this copies the office's
-- parcels across once. parcel_log is left in place, unused, as a record of the old data.
ALTER TABLE IF EXISTS parcel_record ADD COLUMN IF NOT EXISTS sender_name VARCHAR(255);
ALTER TABLE IF EXISTS parcel_record ADD COLUMN IF NOT EXISTS description VARCHAR(500);
ALTER TABLE IF EXISTS parcel_record ADD COLUMN IF NOT EXISTS notes TEXT;
ALTER TABLE IF EXISTS parcel_record ADD COLUMN IF NOT EXISTS legacy_parcel_log_id BIGINT;

CREATE UNIQUE INDEX IF NOT EXISTS uq_parcel_record_legacy_log
    ON parcel_record(legacy_parcel_log_id) WHERE legacy_parcel_log_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_parcel_record_community_status
    ON parcel_record(community_id, status);

DO $$
BEGIN
    IF to_regclass('parcel_log') IS NOT NULL THEN
        INSERT INTO parcel_record (community_id, flat_no, resident_user_id, courier_name, tracking_number,
                                   received_by_guard_id, status, collection_otp, collected_at,
                                   collected_by_user_id, created_at, sender_name, description, notes,
                                   legacy_parcel_log_id)
        SELECT l.community_id, l.flat_number, l.resident_user_id, l.courier_name, l.tracking_number,
               l.received_by,
               CASE l.status::text
                   WHEN 'PICKED_UP' THEN 'COLLECTED'
                   WHEN 'RETURNED'  THEN 'RETURNED'
                   WHEN 'LOST'      THEN 'LOST'
                   ELSE 'AWAITING_PICKUP'
               END,
               CASE WHEN l.status::text IN ('RECEIVED', 'NOTIFIED') THEN l.pickup_otp END,
               l.picked_up_at, l.picked_up_by, COALESCE(l.received_at, l.created_at),
               l.sender_name, l.description, l.notes, l.id
        FROM parcel_log l
        WHERE NOT EXISTS (SELECT 1 FROM parcel_record r WHERE r.legacy_parcel_log_id = l.id);
    END IF;
END $$;
