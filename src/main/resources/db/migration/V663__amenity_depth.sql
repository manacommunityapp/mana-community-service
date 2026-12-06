-- Amenity terms, cancellation limit and pay-later windows, set per amenity.
ALTER TABLE resource ADD COLUMN IF NOT EXISTS terms_and_conditions VARCHAR(4000);
ALTER TABLE resource ADD COLUMN IF NOT EXISTS max_cancellations_per_month INTEGER;
ALTER TABLE resource ADD COLUMN IF NOT EXISTS allow_pay_later BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE resource ADD COLUMN IF NOT EXISTS pay_later_hours INTEGER;

-- What each booking recorded: pay later, accepted terms, and who cancelled it.
ALTER TABLE resource_booking ADD COLUMN IF NOT EXISTS pay_later BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE resource_booking ADD COLUMN IF NOT EXISTS terms_accepted_at TIMESTAMP;
ALTER TABLE resource_booking ADD COLUMN IF NOT EXISTS cancelled_by_resident BOOLEAN NOT NULL DEFAULT FALSE;

-- Residents and flats the office has stopped from booking amenities.
CREATE TABLE IF NOT EXISTS amenity_block (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    resident_name VARCHAR(150),
    flat_no VARCHAR(40),
    tower VARCHAR(50),
    whole_flat BOOLEAN NOT NULL DEFAULT FALSE,
    resource_id BIGINT,
    resource_name VARCHAR(150),
    reason VARCHAR(300) NOT NULL,
    blocked_until DATE,
    created_by VARCHAR(150),
    created_at TIMESTAMP NOT NULL,
    lifted_at TIMESTAMP,
    lifted_by VARCHAR(150)
);
CREATE INDEX IF NOT EXISTS idx_amenity_block_scope ON amenity_block (community_id, lifted_at);

-- Neighbours invited to share a booking.
CREATE TABLE IF NOT EXISTS booking_invite (
    id BIGSERIAL PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    inviter_id BIGINT NOT NULL,
    invitee_id BIGINT NOT NULL,
    invitee_name VARCHAR(150),
    status VARCHAR(10) NOT NULL,
    invited_at TIMESTAMP NOT NULL,
    responded_at TIMESTAMP
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_booking_invite ON booking_invite (booking_id, invitee_id);
CREATE INDEX IF NOT EXISTS idx_booking_invite_invitee ON booking_invite (invitee_id);
