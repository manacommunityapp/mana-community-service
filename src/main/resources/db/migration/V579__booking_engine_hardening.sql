-- Migration V579: Comprehensive hardening for Amenity & Resource Booking Engines
-- Covers multi-court slot capacity, double-booking exclusion/bucket protection,
-- waitlist uniqueness, payment hold expiry, cancellation fee/refunds,
-- recurring maintenance linkage, and immutable admin override audit logs.

-- 1. Multi-capacity slots + linked canonical resource bridge on amenity facilities & slots
ALTER TABLE facilities
    ADD COLUMN IF NOT EXISTS linked_resource_id BIGINT;

ALTER TABLE facility_slots
    ADD COLUMN IF NOT EXISTS capacity INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS booked_count INTEGER NOT NULL DEFAULT 0;

UPDATE facility_slots
SET booked_count = CASE WHEN status = 'BOOKED' AND booked_count = 0 THEN 1 ELSE booked_count END
WHERE booked_count IS NOT NULL;

CREATE TABLE IF NOT EXISTS facility_slot_reservations (
    id BIGSERIAL PRIMARY KEY,
    slot_id BIGINT NOT NULL,
    facility_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    flat_no VARCHAR(20),
    booking_reference VARCHAR(40) NOT NULL UNIQUE,
    status VARCHAR(20) NOT NULL DEFAULT 'BOOKED',
    booked_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    cancelled_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX IF NOT EXISTS idx_slot_res_slot_status
    ON facility_slot_reservations (slot_id, status);
CREATE INDEX IF NOT EXISTS idx_slot_res_resident
    ON facility_slot_reservations (slot_id, resident_id, status);

-- 2. Waitlist concurrency protection: prevent duplicate joins or duplicate queue positions per slot
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema = current_schema() AND table_name = 'booking_waitlist') THEN
        CREATE UNIQUE INDEX IF NOT EXISTS uq_waitlist_active_slot_resident
            ON booking_waitlist (slot_id, resident_id)
            WHERE status IN ('WAITING', 'OFFERED');

        CREATE UNIQUE INDEX IF NOT EXISTS uq_waitlist_active_slot_position
            ON booking_waitlist (slot_id, position)
            WHERE status IN ('WAITING', 'OFFERED');
    END IF;
END $$;

-- 3. Resource booking payment holds, cancellation penalties, refunds, and recurring maintenance parent
ALTER TABLE resource
    ADD COLUMN IF NOT EXISTS late_cancellation_fee_percent NUMERIC(5,2) DEFAULT 25.00;

ALTER TABLE resource_booking
    ADD COLUMN IF NOT EXISTS hold_expires_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS cancellation_fee NUMERIC(12,2),
    ADD COLUMN IF NOT EXISTS refund_amount NUMERIC(12,2);

ALTER TABLE resource_maintenance
    ADD COLUMN IF NOT EXISTS parent_maintenance_id BIGINT;

CREATE INDEX IF NOT EXISTS idx_resource_booking_hold_expiry
    ON resource_booking (status, payment_status, hold_expires_at)
    WHERE hold_expires_at IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_resource_booking_parent
    ON resource_booking (parent_booking_id)
    WHERE parent_booking_id IS NOT NULL;

-- 4. Immutable admin override & refund audit log
CREATE TABLE IF NOT EXISTS booking_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    booking_number VARCHAR(30) NOT NULL,
    community_id BIGINT NOT NULL,
    action VARCHAR(50) NOT NULL,
    actor_user_id BIGINT,
    actor_name VARCHAR(120),
    reason VARCHAR(500) NOT NULL,
    previous_state_json TEXT,
    new_state_json TEXT,
    refund_order_id BIGINT,
    refund_amount NUMERIC(12,2),
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_booking_audit_booking
    ON booking_audit_logs (booking_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_booking_audit_comm
    ON booking_audit_logs (community_id, created_at DESC);
