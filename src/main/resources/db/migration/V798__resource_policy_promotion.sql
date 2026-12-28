-- V798: Promoted-listing metadata on resource_access_policy (Phase 9)
ALTER TABLE IF EXISTS manacommunity.resource_access_policy
    ADD COLUMN IF NOT EXISTS is_promoted    BOOLEAN     NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS promotion_tier VARCHAR(24);
