-- V594: Rename columns where V592 incorrectly applied underscore after digit→uppercase transitions.
-- SpringPhysicalNamingStrategy inserts underscore between LETTER and uppercase only,
-- not between DIGIT and uppercase. e.g. p50Ms → p50ms (not p50_ms).
-- Columns with explicit @Column(name=...) were already correct and are not touched here.

ALTER TABLE api_latency_tests RENAME COLUMN p50_ms TO p50ms;
ALTER TABLE api_latency_tests RENAME COLUMN p95_ms TO p95ms;
ALTER TABLE api_latency_tests RENAME COLUMN p99_ms TO p99ms;

ALTER TABLE cutover_snapshots RENAME COLUMN total_expenses18_months TO total_expenses18months;

ALTER TABLE event_loop_snapshots RENAME COLUMN event_loop_lag_p99_ms TO event_loop_lag_p99ms;

ALTER TABLE finops.resident_channel_profiles RENAME COLUMN fcm_p90_ms TO fcm_p90ms;

ALTER TABLE load_test_results RENAME COLUMN p50_latency_ms TO p50latency_ms;
ALTER TABLE load_test_results RENAME COLUMN p95_latency_ms TO p95latency_ms;
ALTER TABLE load_test_results RENAME COLUMN p99_latency_ms TO p99latency_ms;
ALTER TABLE load_test_results RENAME COLUMN target_p95_ms TO target_p95ms;

ALTER TABLE manacommunity.market_cluster_listing RENAME COLUMN s2_cell_id_l13 TO s2cell_id_l13;

ALTER TABLE manacommunity.wearable_health_event RENAME COLUMN spo2_percent TO spo2percent;

ALTER TABLE scan_sessions RENAME COLUMN p95_decode_ms TO p95decode_ms;
ALTER TABLE scan_sessions RENAME COLUMN p99_decode_ms TO p99decode_ms;

ALTER TABLE ta_hardware_simulator_tests RENAME COLUMN p50_latency_ms TO p50latency_ms;
ALTER TABLE ta_hardware_simulator_tests RENAME COLUMN p95_latency_ms TO p95latency_ms;
ALTER TABLE ta_hardware_simulator_tests RENAME COLUMN p99_latency_ms TO p99latency_ms;

ALTER TABLE thread_pool_snapshots RENAME COLUMN p99_task_duration_ms TO p99task_duration_ms;
