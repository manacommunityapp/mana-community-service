-- V594: Rename columns where V592 incorrectly applied underscore after digit→uppercase transitions.
-- SpringPhysicalNamingStrategy inserts underscore between LETTER and uppercase only,
-- not between DIGIT and uppercase. e.g. p50Ms → p50ms (not p50_ms).
-- Safe: if target column already exists (V593 may have added it), drops the wrong-named source column.

DO $$
BEGIN
  -- api_latency_tests: p50_ms → p50ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='api_latency_tests' AND column_name='p50_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='api_latency_tests' AND column_name='p50ms') THEN
      ALTER TABLE api_latency_tests DROP COLUMN p50_ms;
    ELSE
      ALTER TABLE api_latency_tests RENAME COLUMN p50_ms TO p50ms;
    END IF;
  END IF;

  -- api_latency_tests: p95_ms → p95ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='api_latency_tests' AND column_name='p95_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='api_latency_tests' AND column_name='p95ms') THEN
      ALTER TABLE api_latency_tests DROP COLUMN p95_ms;
    ELSE
      ALTER TABLE api_latency_tests RENAME COLUMN p95_ms TO p95ms;
    END IF;
  END IF;

  -- api_latency_tests: p99_ms → p99ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='api_latency_tests' AND column_name='p99_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='api_latency_tests' AND column_name='p99ms') THEN
      ALTER TABLE api_latency_tests DROP COLUMN p99_ms;
    ELSE
      ALTER TABLE api_latency_tests RENAME COLUMN p99_ms TO p99ms;
    END IF;
  END IF;

  -- cutover_snapshots: total_expenses18_months → total_expenses18months
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='cutover_snapshots' AND column_name='total_expenses18_months') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='cutover_snapshots' AND column_name='total_expenses18months') THEN
      ALTER TABLE cutover_snapshots DROP COLUMN total_expenses18_months;
    ELSE
      ALTER TABLE cutover_snapshots RENAME COLUMN total_expenses18_months TO total_expenses18months;
    END IF;
  END IF;

  -- event_loop_snapshots: event_loop_lag_p99_ms → event_loop_lag_p99ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='event_loop_snapshots' AND column_name='event_loop_lag_p99_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='event_loop_snapshots' AND column_name='event_loop_lag_p99ms') THEN
      ALTER TABLE event_loop_snapshots DROP COLUMN event_loop_lag_p99_ms;
    ELSE
      ALTER TABLE event_loop_snapshots RENAME COLUMN event_loop_lag_p99_ms TO event_loop_lag_p99ms;
    END IF;
  END IF;

  -- finops.resident_channel_profiles: fcm_p90_ms → fcm_p90ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='finops' AND table_name='resident_channel_profiles' AND column_name='fcm_p90_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='finops' AND table_name='resident_channel_profiles' AND column_name='fcm_p90ms') THEN
      ALTER TABLE finops.resident_channel_profiles DROP COLUMN fcm_p90_ms;
    ELSE
      ALTER TABLE finops.resident_channel_profiles RENAME COLUMN fcm_p90_ms TO fcm_p90ms;
    END IF;
  END IF;

  -- load_test_results: p50_latency_ms → p50latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='load_test_results' AND column_name='p50_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='load_test_results' AND column_name='p50latency_ms') THEN
      ALTER TABLE load_test_results DROP COLUMN p50_latency_ms;
    ELSE
      ALTER TABLE load_test_results RENAME COLUMN p50_latency_ms TO p50latency_ms;
    END IF;
  END IF;

  -- load_test_results: p95_latency_ms → p95latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='load_test_results' AND column_name='p95_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='load_test_results' AND column_name='p95latency_ms') THEN
      ALTER TABLE load_test_results DROP COLUMN p95_latency_ms;
    ELSE
      ALTER TABLE load_test_results RENAME COLUMN p95_latency_ms TO p95latency_ms;
    END IF;
  END IF;

  -- load_test_results: p99_latency_ms → p99latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='load_test_results' AND column_name='p99_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='load_test_results' AND column_name='p99latency_ms') THEN
      ALTER TABLE load_test_results DROP COLUMN p99_latency_ms;
    ELSE
      ALTER TABLE load_test_results RENAME COLUMN p99_latency_ms TO p99latency_ms;
    END IF;
  END IF;

  -- load_test_results: target_p95_ms → target_p95ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='load_test_results' AND column_name='target_p95_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='load_test_results' AND column_name='target_p95ms') THEN
      ALTER TABLE load_test_results DROP COLUMN target_p95_ms;
    ELSE
      ALTER TABLE load_test_results RENAME COLUMN target_p95_ms TO target_p95ms;
    END IF;
  END IF;

  -- manacommunity.market_cluster_listing: s2_cell_id_l13 → s2cell_id_l13
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='market_cluster_listing' AND column_name='s2_cell_id_l13') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='market_cluster_listing' AND column_name='s2cell_id_l13') THEN
      ALTER TABLE manacommunity.market_cluster_listing DROP COLUMN s2_cell_id_l13;
    ELSE
      ALTER TABLE manacommunity.market_cluster_listing RENAME COLUMN s2_cell_id_l13 TO s2cell_id_l13;
    END IF;
  END IF;

  -- manacommunity.wearable_health_event: spo2_percent → spo2percent
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='wearable_health_event' AND column_name='spo2_percent') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='manacommunity' AND table_name='wearable_health_event' AND column_name='spo2percent') THEN
      ALTER TABLE manacommunity.wearable_health_event DROP COLUMN spo2_percent;
    ELSE
      ALTER TABLE manacommunity.wearable_health_event RENAME COLUMN spo2_percent TO spo2percent;
    END IF;
  END IF;

  -- scan_sessions: p95_decode_ms → p95decode_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='scan_sessions' AND column_name='p95_decode_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='scan_sessions' AND column_name='p95decode_ms') THEN
      ALTER TABLE scan_sessions DROP COLUMN p95_decode_ms;
    ELSE
      ALTER TABLE scan_sessions RENAME COLUMN p95_decode_ms TO p95decode_ms;
    END IF;
  END IF;

  -- scan_sessions: p99_decode_ms → p99decode_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='scan_sessions' AND column_name='p99_decode_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='scan_sessions' AND column_name='p99decode_ms') THEN
      ALTER TABLE scan_sessions DROP COLUMN p99_decode_ms;
    ELSE
      ALTER TABLE scan_sessions RENAME COLUMN p99_decode_ms TO p99decode_ms;
    END IF;
  END IF;

  -- ta_hardware_simulator_tests: p50_latency_ms → p50latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='ta_hardware_simulator_tests' AND column_name='p50_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='ta_hardware_simulator_tests' AND column_name='p50latency_ms') THEN
      ALTER TABLE ta_hardware_simulator_tests DROP COLUMN p50_latency_ms;
    ELSE
      ALTER TABLE ta_hardware_simulator_tests RENAME COLUMN p50_latency_ms TO p50latency_ms;
    END IF;
  END IF;

  -- ta_hardware_simulator_tests: p95_latency_ms → p95latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='ta_hardware_simulator_tests' AND column_name='p95_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='ta_hardware_simulator_tests' AND column_name='p95latency_ms') THEN
      ALTER TABLE ta_hardware_simulator_tests DROP COLUMN p95_latency_ms;
    ELSE
      ALTER TABLE ta_hardware_simulator_tests RENAME COLUMN p95_latency_ms TO p95latency_ms;
    END IF;
  END IF;

  -- ta_hardware_simulator_tests: p99_latency_ms → p99latency_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='ta_hardware_simulator_tests' AND column_name='p99_latency_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='ta_hardware_simulator_tests' AND column_name='p99latency_ms') THEN
      ALTER TABLE ta_hardware_simulator_tests DROP COLUMN p99_latency_ms;
    ELSE
      ALTER TABLE ta_hardware_simulator_tests RENAME COLUMN p99_latency_ms TO p99latency_ms;
    END IF;
  END IF;

  -- thread_pool_snapshots: p99_task_duration_ms → p99task_duration_ms
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='thread_pool_snapshots' AND column_name='p99_task_duration_ms') THEN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='thread_pool_snapshots' AND column_name='p99task_duration_ms') THEN
      ALTER TABLE thread_pool_snapshots DROP COLUMN p99_task_duration_ms;
    ELSE
      ALTER TABLE thread_pool_snapshots RENAME COLUMN p99_task_duration_ms TO p99task_duration_ms;
    END IF;
  END IF;
END $$;
