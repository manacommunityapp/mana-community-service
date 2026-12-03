ALTER TABLE helpdesk_ticket ADD COLUMN IF NOT EXISTS scheduled_at TIMESTAMP;

UPDATE helpdesk_ticket SET closure_otp = NULL WHERE status IN ('OPEN', 'IN_PROGRESS', 'CLOSED');
