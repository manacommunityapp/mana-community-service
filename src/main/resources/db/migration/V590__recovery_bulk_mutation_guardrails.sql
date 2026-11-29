CREATE SCHEMA IF NOT EXISTS recovery;

CREATE TABLE IF NOT EXISTS recovery.bulk_mutation_guardrails (
    guard_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    operation_name VARCHAR(80) NOT NULL,
    requested_rows INTEGER NOT NULL,
    canary_rows INTEGER NOT NULL DEFAULT 0,
    gate_drop_pct INTEGER NOT NULL DEFAULT 0,
    maker_id BIGINT NOT NULL,
    checker_id BIGINT,
    decision VARCHAR(40) NOT NULL,
    reason VARCHAR(300) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
