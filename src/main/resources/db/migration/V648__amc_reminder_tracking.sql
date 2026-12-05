-- Remembers when an AMC renewal reminder last went out, so it repeats weekly rather than daily.
ALTER TABLE helpdesk_asset_amc ADD COLUMN IF NOT EXISTS last_reminder_sent_on DATE;
