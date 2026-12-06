-- Days of overdue maintenance after which a service is paused for a flat. Empty or 0 means never.
ALTER TABLE community_bylaw_config ADD COLUMN IF NOT EXISTS amenity_block_overdue_days INTEGER;
ALTER TABLE community_bylaw_config ADD COLUMN IF NOT EXISTS helpdesk_block_overdue_days INTEGER;
