ALTER TABLE community
    ALTER COLUMN type TYPE VARCHAR(40);

CREATE INDEX IF NOT EXISTS idx_post_public_inter_community
    ON post (visibility, is_deleted, created_at DESC);
