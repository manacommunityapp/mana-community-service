-- A tablet's gate is now assigned by an admin. Until gate_assigned_at is set,
-- gate_name is only what the tablet itself reported.
-- An admin can also block a lost tablet (status = 'BLOCKED').
ALTER TABLE manacommunity.gate_offline_device
    ADD COLUMN IF NOT EXISTS gate_assigned_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS gate_assigned_by BIGINT,
    ADD COLUMN IF NOT EXISTS status_changed_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS status_changed_by BIGINT;

-- Whether a visitor was entering or leaving, for the screen that reviews refused entries.
ALTER TABLE manacommunity.gate_entry_audit
    ADD COLUMN IF NOT EXISTS action VARCHAR(20);

-- Finds whether a tablet has already used an entry number.
CREATE INDEX IF NOT EXISTS idx_gate_audit_device_seq
    ON manacommunity.gate_entry_audit(community_id, device_id, local_seq);
