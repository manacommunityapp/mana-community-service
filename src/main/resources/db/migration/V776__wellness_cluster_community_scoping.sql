-- Link wellness_community_cluster to manacommunity.community so cluster reads/status toggles
-- and dietitian swap moderation enforce society boundaries.
ALTER TABLE IF EXISTS manacommunity.wellness_community_cluster
    ADD COLUMN IF NOT EXISTS community_id BIGINT;

UPDATE manacommunity.wellness_community_cluster w
SET community_id = c.id
FROM manacommunity.community c
WHERE w.community_id IS NULL
  AND LOWER(TRIM(w.society_name)) = LOWER(TRIM(c.name));

CREATE INDEX IF NOT EXISTS idx_wcc_community_id
    ON manacommunity.wellness_community_cluster (community_id);
