-- Booking limits shared by everyone in a flat. Empty or 0 means no limit.
ALTER TABLE resource ADD COLUMN IF NOT EXISTS max_active_bookings_per_flat INTEGER;
ALTER TABLE resource ADD COLUMN IF NOT EXISTS max_bookings_per_flat_per_month INTEGER;
