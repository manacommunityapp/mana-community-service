-- Additional performance indexes for staff module
CREATE INDEX IF NOT EXISTS idx_staff_status ON staff_member (community_id, status);
CREATE INDEX IF NOT EXISTS idx_staff_hire_date ON staff_member (hire_date);
CREATE INDEX IF NOT EXISTS idx_sa_shift ON staff_assignment (shift_definition_id, is_active);
CREATE INDEX IF NOT EXISTS idx_saa_flagged_at ON staff_attendance_anomaly (community_id, status, flagged_at);
CREATE INDEX IF NOT EXISTS idx_sro_pending ON staff_replacement_offer (status, offered_at);

-- Ensure alert columns exist (staff_document may have been created before these were added to V569)
ALTER TABLE staff_document ADD COLUMN IF NOT EXISTS expiry_alert_sent_30d BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE staff_document ADD COLUMN IF NOT EXISTS expiry_alert_sent_7d  BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_sd_30d_alert ON staff_document (expiry_date, expiry_alert_sent_30d, status);
CREATE INDEX IF NOT EXISTS idx_sd_7d_alert ON staff_document (expiry_date, expiry_alert_sent_7d, status);
