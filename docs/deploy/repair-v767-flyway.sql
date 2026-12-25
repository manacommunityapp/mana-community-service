-- Flyway checksum repair runbook for V767__community_types_and_inter_community_network.sql
--
-- Background:
--   Commit 889328e6 updated V767 to index `post.is_deleted` (the actual column name).
--   Any environment that already ran the earlier V767 file will fail startup with a
--   Flyway checksum mismatch for version '767'.
--
-- Recommended (preferred): run Flyway repair via Maven/CLI before restarting the service:
--   ./mvnw flyway:repair
--
-- Alternative (manual SQL when Flyway CLI is unavailable on the target host):
--   1. Inspect the recorded V767 entry and confirm whether the old index was created:
SELECT installed_rank, version, description, checksum, success
FROM flyway_schema_history
WHERE version = '767';
--
--   2. Check whether the corrected index already exists on `post`:
SELECT indexname, indexdef
FROM pg_indexes
WHERE tablename = 'post'
  AND indexname = 'idx_post_public_inter_community';
--
--   3. If needed, ensure the corrected schema objects from V767 are applied idempotently:
ALTER TABLE community
    ALTER COLUMN type TYPE VARCHAR(40);

CREATE INDEX IF NOT EXISTS idx_post_public_inter_community
    ON post (visibility, is_deleted, created_at DESC);
--
--   4. Update the Flyway history checksum to match the current V767 file
--      (replace <CURRENT_V767_CRC32> with the checksum reported by Flyway's startup error,
--       or run `./mvnw flyway:repair` instead of manual UPDATE):
-- UPDATE flyway_schema_history
-- SET checksum = <CURRENT_V767_CRC32>
-- WHERE version = '767';
