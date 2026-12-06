-- Second checkpoint (tower lobby) for visitors who already passed the main gate.
ALTER TABLE visitor_pass ADD COLUMN IF NOT EXISTS tower_arrived_at TIMESTAMP;
ALTER TABLE visitor_pass ADD COLUMN IF NOT EXISTS tower_guard VARCHAR(100);

-- Per-person entry details for group invites.
ALTER TABLE visitor_group_guest ADD COLUMN IF NOT EXISTS checked_in_at TIMESTAMP;
ALTER TABLE visitor_group_guest ADD COLUMN IF NOT EXISTS checked_in_by VARCHAR(100);
ALTER TABLE visitor_group_guest ADD COLUMN IF NOT EXISTS entry_photo TEXT;
