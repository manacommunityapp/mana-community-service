-- Make sports feed tenant ownership canonical and enforce the relationships used by
-- feed queries. Existing data is normalized before the constraints are installed.

-- V592's generated fallback table definition used a text column named `config`
-- instead of the mapped `config_id` relation. Repair that shape for databases
-- that were bootstrapped from the fallback DDL.
ALTER TABLE manacommunity.sports_tournament_match
    ADD COLUMN IF NOT EXISTS config_id BIGINT;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'manacommunity'
          AND table_name = 'sports_tournament_match'
          AND column_name = 'config'
          AND data_type IN ('character varying', 'text')
    ) THEN
        EXECUTE $sql$
            UPDATE manacommunity.sports_tournament_match
            SET config_id = NULLIF(BTRIM(config), '')::BIGINT
            WHERE config_id IS NULL AND BTRIM(config) ~ '^[0-9]+$'
        $sql$;
    END IF;

    IF EXISTS (SELECT 1 FROM manacommunity.sports_tournament_match WHERE config_id IS NULL) THEN
        RAISE EXCEPTION 'Sports matches without a resolvable config_id remain; repair before V609';
    END IF;
END $$;

ALTER TABLE manacommunity.sports_tournament_match
    ALTER COLUMN config_id SET NOT NULL;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM manacommunity.sports_tournament_config c
        JOIN manacommunity.sports_event e ON e.id = c.event_id
        WHERE c.event_id IS NOT NULL
          AND e.community_id IS NULL
          AND NOT EXISTS (
              SELECT 1
              FROM manacommunity.sports_tournament t
              WHERE t.id = e.tournament_id AND t.community_id IS NOT NULL
          )
        GROUP BY c.event_id
        HAVING COUNT(DISTINCT c.community_id) > 1
    ) THEN
        RAISE EXCEPTION 'A community-less sports event has configs in multiple communities; repair before V609';
    END IF;
END $$;

-- Backfill legacy event community IDs from their tournament or their single
-- linked config. Config and match ownership then follows the canonical parent.
UPDATE manacommunity.sports_event e
SET community_id = t.community_id
FROM manacommunity.sports_tournament t
WHERE e.tournament_id = t.id
  AND e.community_id IS NULL
  AND t.community_id IS NOT NULL;

UPDATE manacommunity.sports_event e
SET community_id = linked.community_id
FROM (
    SELECT event_id, MIN(community_id) AS community_id
    FROM manacommunity.sports_tournament_config
    WHERE event_id IS NOT NULL AND community_id IS NOT NULL
    GROUP BY event_id
) linked
WHERE e.id = linked.event_id AND e.community_id IS NULL;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM manacommunity.sports_event WHERE community_id IS NULL) THEN
        RAISE EXCEPTION 'Sports events without community ownership remain; repair before V609';
    END IF;
END $$;

UPDATE manacommunity.sports_tournament_config c
SET community_id = e.community_id
FROM manacommunity.sports_event e
WHERE c.event_id = e.id
  AND c.community_id IS DISTINCT FROM e.community_id;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM manacommunity.sports_tournament_config WHERE community_id IS NULL) THEN
        RAISE EXCEPTION 'Sports configs without community ownership remain; repair before V609';
    END IF;
END $$;

UPDATE manacommunity.sports_tournament_match m
SET community_id = c.community_id
FROM manacommunity.sports_tournament_config c
WHERE m.config_id = c.id
  AND m.community_id IS DISTINCT FROM c.community_id;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM manacommunity.sports_tournament_match WHERE community_id IS NULL) THEN
        RAISE EXCEPTION 'Sports matches without community ownership remain; repair before V609';
    END IF;
END $$;

ALTER TABLE manacommunity.sports_event
    ALTER COLUMN community_id SET NOT NULL;
ALTER TABLE manacommunity.sports_tournament_config
    ALTER COLUMN community_id SET NOT NULL;
ALTER TABLE manacommunity.sports_tournament_match
    ALTER COLUMN community_id SET NOT NULL;

-- Composite unique indexes let foreign keys enforce that each child belongs to
-- the same community as its parent, not merely that both IDs exist.
CREATE UNIQUE INDEX IF NOT EXISTS uq_sports_event_id_community
    ON manacommunity.sports_event(id, community_id);
CREATE UNIQUE INDEX IF NOT EXISTS uq_sports_config_id_community
    ON manacommunity.sports_tournament_config(id, community_id);
CREATE INDEX IF NOT EXISTS idx_sports_event_community_v609
    ON manacommunity.sports_event(community_id);
CREATE INDEX IF NOT EXISTS idx_sports_config_community_event_v609
    ON manacommunity.sports_tournament_config(community_id, event_id);
CREATE INDEX IF NOT EXISTS idx_sports_match_config_community_v609
    ON manacommunity.sports_tournament_match(config_id, community_id);

ALTER TABLE manacommunity.sports_tournament_config
    DROP CONSTRAINT IF EXISTS fk_sports_config_event_community;
ALTER TABLE manacommunity.sports_tournament_config
    ADD CONSTRAINT fk_sports_config_event_community
    FOREIGN KEY (event_id, community_id)
    REFERENCES manacommunity.sports_event(id, community_id)
    ON UPDATE CASCADE;

ALTER TABLE manacommunity.sports_tournament_match
    DROP CONSTRAINT IF EXISTS fk_sports_match_config_community;
ALTER TABLE manacommunity.sports_tournament_match
    ADD CONSTRAINT fk_sports_match_config_community
    FOREIGN KEY (config_id, community_id)
    REFERENCES manacommunity.sports_tournament_config(id, community_id)
    ON UPDATE CASCADE ON DELETE CASCADE;

-- The single-column community FKs are retained from earlier schema versions;
-- add them where old installations did not have them.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'manacommunity.sports_event'::regclass
          AND contype = 'f'
          AND conkey = ARRAY[(SELECT attnum FROM pg_attribute
                              WHERE attrelid = 'manacommunity.sports_event'::regclass
                                AND attname = 'community_id')::smallint]
          AND confrelid = 'manacommunity.community'::regclass
    ) THEN
        ALTER TABLE manacommunity.sports_event
            ADD CONSTRAINT fk_sports_event_community
            FOREIGN KEY (community_id) REFERENCES manacommunity.community(id) ON DELETE CASCADE;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'manacommunity.sports_tournament_config'::regclass
          AND contype = 'f'
          AND conkey = ARRAY[(SELECT attnum FROM pg_attribute
                              WHERE attrelid = 'manacommunity.sports_tournament_config'::regclass
                                AND attname = 'community_id')::smallint]
          AND confrelid = 'manacommunity.community'::regclass
    ) THEN
        ALTER TABLE manacommunity.sports_tournament_config
            ADD CONSTRAINT fk_sports_config_community
            FOREIGN KEY (community_id) REFERENCES manacommunity.community(id) ON DELETE CASCADE;
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'manacommunity.sports_tournament_match'::regclass
          AND contype = 'f'
          AND conkey = ARRAY[(SELECT attnum FROM pg_attribute
                              WHERE attrelid = 'manacommunity.sports_tournament_match'::regclass
                                AND attname = 'community_id')::smallint]
          AND confrelid = 'manacommunity.community'::regclass
    ) THEN
        ALTER TABLE manacommunity.sports_tournament_match
            ADD CONSTRAINT fk_sports_match_community
            FOREIGN KEY (community_id) REFERENCES manacommunity.community(id) ON DELETE CASCADE;
    END IF;
END $$;

-- Match the mobile feed's community/status/date filters and result ordering.
CREATE INDEX IF NOT EXISTS idx_sports_match_feed_live
    ON manacommunity.sports_tournament_match(community_id, scheduled_at DESC)
    WHERE status IN ('LIVE', 'IN_PROGRESS');

CREATE INDEX IF NOT EXISTS idx_sports_match_feed_upcoming
    ON manacommunity.sports_tournament_match(community_id, scheduled_at ASC)
    WHERE status IN ('SCHEDULED', 'PUBLISHED');

CREATE INDEX IF NOT EXISTS idx_sports_match_feed_completed
    ON manacommunity.sports_tournament_match
       (community_id, (COALESCE(completed_at, scheduled_at)) DESC)
    WHERE status = 'COMPLETED';
