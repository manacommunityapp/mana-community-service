-- Proof that a home service job was done: photos, when it was completed, and wrong PIN attempts.
ALTER TABLE IF EXISTS manacommunity.home_service_bookings
    ADD COLUMN IF NOT EXISTS completion_attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS before_photo_url TEXT,
    ADD COLUMN IF NOT EXISTS after_photo_url TEXT,
    ADD COLUMN IF NOT EXISTS completed_at TIMESTAMP;
