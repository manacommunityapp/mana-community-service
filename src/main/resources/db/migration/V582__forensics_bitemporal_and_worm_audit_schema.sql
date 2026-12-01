-- Durable bitemporal ledger and append-only audit storage.

CREATE SCHEMA IF NOT EXISTS forensics;

CREATE TABLE IF NOT EXISTS forensics.bitemporal_ledger_events (
    event_id           UUID PRIMARY KEY,
    society_id         BIGINT NOT NULL,
    flat_id            BIGINT NOT NULL,
    unit_code          VARCHAR(40) NOT NULL,
    stream_version     BIGINT NOT NULL,
    global_seq         BIGINT NOT NULL,
    event_type         VARCHAR(60) NOT NULL,
    effective_date     DATE NOT NULL,
    recorded_at        TIMESTAMPTZ NOT NULL,
    signed_amount_paise BIGINT NOT NULL,
    causes_event_id    UUID,
    reason_code        VARCHAR(160),
    actor_name         VARCHAR(120) NOT NULL,
    idempotency_key    VARCHAR(128) NOT NULL,
    lines_json         TEXT NOT NULL,
    prev_event_hash    VARCHAR(64) NOT NULL,
    event_hash         VARCHAR(64) NOT NULL,
    CONSTRAINT uq_forensics_ledger_idempotency UNIQUE (society_id, idempotency_key),
    CONSTRAINT uq_forensics_ledger_flat_version UNIQUE (society_id, flat_id, stream_version),
    CONSTRAINT uq_forensics_ledger_global_seq UNIQUE (society_id, global_seq)
);

CREATE INDEX IF NOT EXISTS idx_forensics_ledger_flat_stream
    ON forensics.bitemporal_ledger_events (society_id, flat_id, stream_version);

CREATE INDEX IF NOT EXISTS idx_forensics_ledger_recorded
    ON forensics.bitemporal_ledger_events (society_id, recorded_at);

CREATE TABLE IF NOT EXISTS forensics.ledger_checkpoints (
    checkpoint_id   UUID PRIMARY KEY,
    society_id      BIGINT NOT NULL,
    flat_id         BIGINT NOT NULL,
    unit_code       VARCHAR(40) NOT NULL,
    checkpoint_date DATE NOT NULL,
    recorded_cutoff TIMESTAMPTZ NOT NULL,
    stream_version  BIGINT NOT NULL,
    balance_paise   BIGINT NOT NULL,
    state_hash      VARCHAR(64) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_forensics_checkpoint_lookup
    ON forensics.ledger_checkpoints (society_id, flat_id, recorded_cutoff, stream_version DESC);

CREATE TABLE IF NOT EXISTS forensics.worm_audit_events (
    audit_id       UUID PRIMARY KEY,
    society_id     BIGINT NOT NULL,
    seq_no         BIGINT NOT NULL,
    action_type    VARCHAR(60) NOT NULL,
    risk_tier      VARCHAR(20) NOT NULL,
    resource_type  VARCHAR(50) NOT NULL,
    resource_id    VARCHAR(100) NOT NULL,
    actor_id       BIGINT NOT NULL,
    actor_name     VARCHAR(120) NOT NULL,
    checker_id     BIGINT,
    checker_name   VARCHAR(120),
    reason         VARCHAR(300) NOT NULL,
    old_value_json TEXT NOT NULL,
    new_value_json TEXT NOT NULL,
    tombstoned     BOOLEAN NOT NULL DEFAULT FALSE,
    ip_address     VARCHAR(64) NOT NULL,
    correlation_id VARCHAR(100) NOT NULL,
    prev_hash      VARCHAR(64) NOT NULL,
    record_hash    VARCHAR(64) NOT NULL,
    ecdsa_signature VARCHAR(256) NOT NULL,
    recorded_at    TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_forensics_worm_audit_seq UNIQUE (society_id, seq_no)
);

CREATE INDEX IF NOT EXISTS idx_forensics_worm_audit_society_seq
    ON forensics.worm_audit_events (society_id, seq_no);

CREATE TABLE IF NOT EXISTS forensics.external_merkle_anchors (
    anchor_id        UUID PRIMARY KEY,
    society_id       BIGINT NOT NULL,
    seq_from          BIGINT NOT NULL,
    seq_to            BIGINT NOT NULL,
    event_count       INTEGER NOT NULL,
    head_hash         VARCHAR(64) NOT NULL,
    merkle_root       VARCHAR(64) NOT NULL,
    ecdsa_signature   VARCHAR(256) NOT NULL,
    worm_bucket_uri   VARCHAR(240) NOT NULL,
    object_lock_mode  VARCHAR(30) NOT NULL DEFAULT 'COMPLIANCE',
    retention_until   TIMESTAMPTZ NOT NULL,
    anchored_at       TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_forensics_anchor_range UNIQUE (society_id, seq_from, seq_to)
);

CREATE INDEX IF NOT EXISTS idx_forensics_anchor_society_seq
    ON forensics.external_merkle_anchors (society_id, seq_to DESC);
