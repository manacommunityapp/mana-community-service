-- Hibernate's physical naming maps eventLoopLagP99Ms to event_loop_lagp99ms.
-- Earlier generated migrations inserted extra underscores around the numeric suffix.
DO $$
DECLARE
    source_column TEXT;
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'manacommunity'
          AND table_name = 'event_loop_snapshots'
          AND column_name = 'event_loop_lagp99ms'
    ) THEN
        IF EXISTS (
            SELECT 1 FROM information_schema.columns
             WHERE table_schema = 'manacommunity'
               AND table_name = 'event_loop_snapshots'
               AND column_name = 'event_loop_lag_p99ms'
        ) THEN
            source_column := 'event_loop_lag_p99ms';
        ELSIF EXISTS (
            SELECT 1 FROM information_schema.columns
             WHERE table_schema = 'manacommunity'
               AND table_name = 'event_loop_snapshots'
               AND column_name = 'event_loop_lag_p99_ms'
        ) THEN
            source_column := 'event_loop_lag_p99_ms';
        END IF;

        IF source_column IS NOT NULL THEN
            EXECUTE format(
                'ALTER TABLE manacommunity.event_loop_snapshots RENAME COLUMN %I TO event_loop_lagp99ms',
                source_column
            );
        END IF;
    END IF;
END $$;
