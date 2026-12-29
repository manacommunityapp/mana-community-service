-- V799: Server-authoritative optional registration fee on sports_event (PS-2)
ALTER TABLE IF EXISTS manacommunity.sports_event
    ADD COLUMN IF NOT EXISTS registration_fee NUMERIC(12, 2);
