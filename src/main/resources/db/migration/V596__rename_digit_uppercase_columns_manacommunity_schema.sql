-- V596: Re-run the digit→uppercase column renames for tables that were created without an explicit
-- schema by V592. Those tables landed in the manacommunity schema (Flyway default), so V594's
-- checks against table_schema='public' found nothing and skipped them.

DO $$
BEGIN
  -- api_latency_tests: p50_ms → p50ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='api_latency_tests' AND column_name='p50_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='api_latency_tests' AND column_name='p50ms') THEN
      ALTER TABLE manacommunity.api_latency_tests DROP COLUMN p50_ms;
    ELSE
      ALTER TABLE manacommunity.api_latency_tests RENAME COLUMN p50_ms TO p50ms;
    END IF;
  END IF;

  -- api_latency_tests: p95_ms → p95ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='api_latency_tests' AND column_name='p95_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='api_latency_tests' AND column_name='p95ms') THEN
      ALTER TABLE manacommunity.api_latency_tests DROP COLUMN p95_ms;
    ELSE
      ALTER TABLE manacommunity.api_latency_tests RENAME COLUMN p95_ms TO p95ms;
    END IF;
  END IF;

  -- api_latency_tests: p99_ms → p99ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='api_latency_tests' AND column_name='p99_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='api_latency_tests' AND column_name='p99ms') THEN
      ALTER TABLE manacommunity.api_latency_tests DROP COLUMN p99_ms;
    ELSE
      ALTER TABLE manacommunity.api_latency_tests RENAME COLUMN p99_ms TO p99ms;
    END IF;
  END IF;

  -- cutover_snapshots: total_expenses18_months → total_expenses18months
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='cutover_snapshots' AND column_name='total_expenses18_months') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='cutover_snapshots' AND column_name='total_expenses18months') THEN
      ALTER TABLE manacommunity.cutover_snapshots DROP COLUMN total_expenses18_months;
    ELSE
      ALTER TABLE manacommunity.cutover_snapshots RENAME COLUMN total_expenses18_months TO total_expenses18months;
    END IF;
  END IF;

  -- event_loop_snapshots: event_loop_lag_p99_ms → event_loop_lag_p99ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='event_loop_snapshots' AND column_name='event_loop_lag_p99_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='event_loop_snapshots' AND column_name='event_loop_lag_p99ms') THEN
      ALTER TABLE manacommunity.event_loop_snapshots DROP COLUMN event_loop_lag_p99_ms;
    ELSE
      ALTER TABLE manacommunity.event_loop_snapshots RENAME COLUMN event_loop_lag_p99_ms TO event_loop_lag_p99ms;
    END IF;
  END IF;

  -- load_test_results: p50_latency_ms → p50latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='load_test_results' AND column_name='p50_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='load_test_results' AND column_name='p50latency_ms') THEN
      ALTER TABLE manacommunity.load_test_results DROP COLUMN p50_latency_ms;
    ELSE
      ALTER TABLE manacommunity.load_test_results RENAME COLUMN p50_latency_ms TO p50latency_ms;
    END IF;
  END IF;

  -- load_test_results: p95_latency_ms → p95latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='load_test_results' AND column_name='p95_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='load_test_results' AND column_name='p95latency_ms') THEN
      ALTER TABLE manacommunity.load_test_results DROP COLUMN p95_latency_ms;
    ELSE
      ALTER TABLE manacommunity.load_test_results RENAME COLUMN p95_latency_ms TO p95latency_ms;
    END IF;
  END IF;

  -- load_test_results: p99_latency_ms → p99latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='load_test_results' AND column_name='p99_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='load_test_results' AND column_name='p99latency_ms') THEN
      ALTER TABLE manacommunity.load_test_results DROP COLUMN p99_latency_ms;
    ELSE
      ALTER TABLE manacommunity.load_test_results RENAME COLUMN p99_latency_ms TO p99latency_ms;
    END IF;
  END IF;

  -- load_test_results: target_p95_ms → target_p95ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='load_test_results' AND column_name='target_p95_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='load_test_results' AND column_name='target_p95ms') THEN
      ALTER TABLE manacommunity.load_test_results DROP COLUMN target_p95_ms;
    ELSE
      ALTER TABLE manacommunity.load_test_results RENAME COLUMN target_p95_ms TO target_p95ms;
    END IF;
  END IF;

  -- scan_sessions: p95_decode_ms → p95decode_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='scan_sessions' AND column_name='p95_decode_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='scan_sessions' AND column_name='p95decode_ms') THEN
      ALTER TABLE manacommunity.scan_sessions DROP COLUMN p95_decode_ms;
    ELSE
      ALTER TABLE manacommunity.scan_sessions RENAME COLUMN p95_decode_ms TO p95decode_ms;
    END IF;
  END IF;

  -- scan_sessions: p99_decode_ms → p99decode_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='scan_sessions' AND column_name='p99_decode_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='scan_sessions' AND column_name='p99decode_ms') THEN
      ALTER TABLE manacommunity.scan_sessions DROP COLUMN p99_decode_ms;
    ELSE
      ALTER TABLE manacommunity.scan_sessions RENAME COLUMN p99_decode_ms TO p99decode_ms;
    END IF;
  END IF;

  -- ta_hardware_simulator_tests: p50_latency_ms → p50latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='ta_hardware_simulator_tests' AND column_name='p50_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='ta_hardware_simulator_tests' AND column_name='p50latency_ms') THEN
      ALTER TABLE manacommunity.ta_hardware_simulator_tests DROP COLUMN p50_latency_ms;
    ELSE
      ALTER TABLE manacommunity.ta_hardware_simulator_tests RENAME COLUMN p50_latency_ms TO p50latency_ms;
    END IF;
  END IF;

  -- ta_hardware_simulator_tests: p95_latency_ms → p95latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='ta_hardware_simulator_tests' AND column_name='p95_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='ta_hardware_simulator_tests' AND column_name='p95latency_ms') THEN
      ALTER TABLE manacommunity.ta_hardware_simulator_tests DROP COLUMN p95_latency_ms;
    ELSE
      ALTER TABLE manacommunity.ta_hardware_simulator_tests RENAME COLUMN p95_latency_ms TO p95latency_ms;
    END IF;
  END IF;

  -- ta_hardware_simulator_tests: p99_latency_ms → p99latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='ta_hardware_simulator_tests' AND column_name='p99_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='ta_hardware_simulator_tests' AND column_name='p99latency_ms') THEN
      ALTER TABLE manacommunity.ta_hardware_simulator_tests DROP COLUMN p99_latency_ms;
    ELSE
      ALTER TABLE manacommunity.ta_hardware_simulator_tests RENAME COLUMN p99_latency_ms TO p99latency_ms;
    END IF;
  END IF;

  -- thread_pool_snapshots: p99_task_duration_ms → p99task_duration_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='thread_pool_snapshots' AND column_name='p99_task_duration_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='thread_pool_snapshots' AND column_name='p99task_duration_ms') THEN
      ALTER TABLE manacommunity.thread_pool_snapshots DROP COLUMN p99_task_duration_ms;
    ELSE
      ALTER TABLE manacommunity.thread_pool_snapshots RENAME COLUMN p99_task_duration_ms TO p99task_duration_ms;
    END IF;
  END IF;
END $$;
