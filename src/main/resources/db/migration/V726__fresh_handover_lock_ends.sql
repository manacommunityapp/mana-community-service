-- Five wrong delivery codes used to lock a Fresh delivery until an admin closed
-- it. The lock now ends by itself after 15 minutes; this records when.
ALTER TABLE IF EXISTS manacommunity.fresh_fulfilment_group
    ADD COLUMN IF NOT EXISTS handover_locked_until TIMESTAMPTZ;
