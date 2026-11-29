CREATE TABLE IF NOT EXISTS recovery.emergency_gate_overrides (
    override_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    feature_key VARCHAR(80) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    deactivated_since TIMESTAMP WITH TIME ZONE NOT NULL,
    max_rows_guardrail INTEGER NOT NULL DEFAULT 50,
    canary_abort_threshold_pct INTEGER NOT NULL DEFAULT 5,
    activated_by VARCHAR(100) NOT NULL,
    activated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    deactivated_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS recovery.gst_backfill_jobs (
    job_id UUID PRIMARY KEY,
    incident_ref VARCHAR(80) NOT NULL,
    status VARCHAR(40) NOT NULL,
    settlement_mode VARCHAR(40) NOT NULL DEFAULT 'ROLL_TO_NEXT_CYCLE',
    affected_societies INTEGER NOT NULL DEFAULT 0,
    affected_flats INTEGER NOT NULL DEFAULT 0,
    processed_items INTEGER NOT NULL DEFAULT 0,
    total_delta_paise BIGINT NOT NULL DEFAULT 0,
    current_batch_size INTEGER NOT NULL DEFAULT 100,
    last_replica_lag_ms INTEGER NOT NULL DEFAULT 0,
    sleep_interval_ms INTEGER NOT NULL DEFAULT 20,
    treasurer_notified_count INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS recovery.gst_backfill_items (
    item_id UUID PRIMARY KEY,
    job_id UUID NOT NULL,
    society_id BIGINT NOT NULL,
    flat_id BIGINT NOT NULL,
    unit_code VARCHAR(40) NOT NULL,
    original_voucher_id UUID NOT NULL,
    billed_gst_paise BIGINT NOT NULL,
    expected_gst_paise BIGINT NOT NULL,
    delta_paise BIGINT NOT NULL,
    debit_note_number VARCHAR(80) NOT NULL,
    idempotency_key VARCHAR(140) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'DRY_RUN',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS recovery.rfid_tag_snapshots (
    tag_id VARCHAR(64) PRIMARY KEY,
    society_id BIGINT NOT NULL,
    vehicle_number VARCHAR(32) NOT NULL,
    flat_unit_code VARCHAR(40) NOT NULL,
    tag_status VARCHAR(24) NOT NULL,
    pre_incident_status VARCHAR(24) NOT NULL,
    blacklisted BOOLEAN NOT NULL DEFAULT FALSE,
    updated_by VARCHAR(100) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);
