-- Hibernate maps LoadTestResult.targetP95Ms to targetp95ms. Previous generated
-- migrations normalized the numeric suffix but retained an extra underscore.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'manacommunity'
          AND table_name = 'load_test_results'
          AND column_name = 'targetp95ms'
    ) AND EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'manacommunity'
          AND table_name = 'load_test_results'
          AND column_name = 'target_p95ms'
    ) THEN
        ALTER TABLE manacommunity.load_test_results
            RENAME COLUMN target_p95ms TO targetp95ms;
    END IF;
END $$;
