-- When a stall payment arrives late or for the wrong amount, the booking records when its refund became due.
-- Only bookings with this time are refunded automatically. Earlier ones stay with the organiser.
ALTER TABLE IF EXISTS market_booking ADD COLUMN IF NOT EXISTS refund_due_at TIMESTAMP;
