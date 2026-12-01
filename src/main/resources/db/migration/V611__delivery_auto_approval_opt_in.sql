-- Existing auto-approval booleans were created with permissive defaults and do
-- not prove that the resident explicitly opted in. Keep those stored preferences
-- intact, but require a new explicit opt-in before they can authorize entry.
ALTER TABLE IF EXISTS resident_delivery_preferences
    ADD COLUMN IF NOT EXISTS auto_approval_opted_in BOOLEAN NOT NULL DEFAULT FALSE;
