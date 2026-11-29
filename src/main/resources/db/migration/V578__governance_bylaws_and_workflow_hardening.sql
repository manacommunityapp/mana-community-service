-- V551: Community bylaws engine, one-flat-one-vote ballot dedupe, resolution voting,
-- multi-member committee approvals, decoupled anonymous poll receipts, and Vault SHA-256 integrity.

CREATE TABLE IF NOT EXISTS community_bylaw_config (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL UNIQUE,
    default_quorum_pct NUMERIC(5,2) NOT NULL DEFAULT 25.00,
    agm_notice_days_prior INT NOT NULL DEFAULT 14,
    defaulter_cutoff_days INT NOT NULL DEFAULT 90,
    max_proxies_per_holder INT NOT NULL DEFAULT 2,
    default_voting_mode VARCHAR(30) NOT NULL DEFAULT 'ONE_FLAT_ONE_VOTE',
    owners_only_voting BOOLEAN NOT NULL DEFAULT TRUE,
    simple_majority_pct NUMERIC(5,2) NOT NULL DEFAULT 50.00,
    special_resolution_pct NUMERIC(5,2) NOT NULL DEFAULT 66.67,
    committee_approval_required_above NUMERIC(14,2) NOT NULL DEFAULT 50000.00,
    committee_min_approvals INT NOT NULL DEFAULT 3,
    secret_ballot_required_for_elections BOOLEAN NOT NULL DEFAULT TRUE,
    nomination_window_days INT NOT NULL DEFAULT 7,
    voting_window_days INT NOT NULL DEFAULT 3,
    quiet_hours_start VARCHAR(10) NOT NULL DEFAULT '22:00',
    quiet_hours_end VARCHAR(10) NOT NULL DEFAULT '07:00',
    pet_rules TEXT,
    renovation_rules TEXT,
    parking_rules TEXT,
    custom_rules_json TEXT,
    version INT NOT NULL DEFAULT 1,
    updated_by BIGINT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS governance_ballot_vote (
    id BIGSERIAL PRIMARY KEY,
    ballot_id BIGINT NOT NULL REFERENCES governance_ballot(id) ON DELETE CASCADE,
    community_id BIGINT NOT NULL,
    flat_id BIGINT NOT NULL,
    voter_user_id BIGINT NOT NULL,
    selected_option VARCHAR(255) NOT NULL,
    weight_applied NUMERIC(12,2) NOT NULL DEFAULT 1.00,
    eligibility_snapshot TEXT,
    receipt_hash VARCHAR(128) NOT NULL,
    cast_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_gov_ballot_flat UNIQUE (ballot_id, flat_id),
    CONSTRAINT uq_gov_ballot_user UNIQUE (ballot_id, voter_user_id)
);

ALTER TABLE governance_resolution ADD COLUMN IF NOT EXISTS resolution_type VARCHAR(20) NOT NULL DEFAULT 'ORDINARY';
ALTER TABLE governance_resolution ADD COLUMN IF NOT EXISTS threshold_pct NUMERIC(5,2) NOT NULL DEFAULT 50.00;
ALTER TABLE governance_resolution ADD COLUMN IF NOT EXISTS approval_pct NUMERIC(5,2);
ALTER TABLE governance_resolution ADD COLUMN IF NOT EXISTS finalized_at TIMESTAMPTZ;
ALTER TABLE governance_resolution ADD COLUMN IF NOT EXISTS finalized_by BIGINT;
ALTER TABLE governance_resolution ADD COLUMN IF NOT EXISTS meeting_id BIGINT;

CREATE TABLE IF NOT EXISTS governance_resolution_vote (
    id BIGSERIAL PRIMARY KEY,
    resolution_id BIGINT NOT NULL REFERENCES governance_resolution(id) ON DELETE CASCADE,
    community_id BIGINT NOT NULL,
    flat_id BIGINT NOT NULL,
    voter_user_id BIGINT NOT NULL,
    vote_choice VARCHAR(20) NOT NULL,
    weight_applied NUMERIC(12,2) NOT NULL DEFAULT 1.00,
    receipt_hash VARCHAR(128) NOT NULL,
    cast_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_gov_res_flat UNIQUE (resolution_id, flat_id),
    CONSTRAINT uq_gov_res_user UNIQUE (resolution_id, voter_user_id)
);

CREATE TABLE IF NOT EXISTS governance_committee_approval (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    request_type VARCHAR(40) NOT NULL,
    reference_id VARCHAR(80),
    title VARCHAR(255) NOT NULL,
    description TEXT,
    amount NUMERIC(14,2),
    requested_by BIGINT NOT NULL,
    required_approvals INT NOT NULL DEFAULT 3,
    approvals_count INT NOT NULL DEFAULT 0,
    rejections_count INT NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    decided_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS governance_committee_signoff (
    id BIGSERIAL PRIMARY KEY,
    approval_id BIGINT NOT NULL REFERENCES governance_committee_approval(id) ON DELETE CASCADE,
    member_user_id BIGINT NOT NULL,
    decision VARCHAR(20) NOT NULL,
    remarks TEXT,
    signed_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_gov_approval_member UNIQUE (approval_id, member_user_id)
);

CREATE TABLE IF NOT EXISTS poll_secret_voter_roll (
    id BIGSERIAL PRIMARY KEY,
    poll_id BIGINT NOT NULL,
    voter_user_id BIGINT NOT NULL,
    flat_id BIGINT,
    voted_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_poll_secret_roll_user UNIQUE (poll_id, voter_user_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_poll_secret_roll_flat
    ON poll_secret_voter_roll (poll_id, flat_id)
    WHERE flat_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS poll_secret_receipt (
    id BIGSERIAL PRIMARY KEY,
    poll_id BIGINT NOT NULL,
    option_id BIGINT NOT NULL,
    nullifier_hash VARCHAR(128) NOT NULL,
    receipt_code VARCHAR(32) NOT NULL,
    weight_applied NUMERIC(12,2) NOT NULL DEFAULT 1.00,
    eligibility_snapshot TEXT,
    cast_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_poll_secret_nullifier UNIQUE (poll_id, nullifier_hash, option_id)
);

ALTER TABLE governance_vault_document ADD COLUMN IF NOT EXISTS sha256_hash VARCHAR(64);
ALTER TABLE governance_vault_document ADD COLUMN IF NOT EXISTS sealed_at TIMESTAMPTZ;
ALTER TABLE governance_vault_document ADD COLUMN IF NOT EXISTS digital_seal_verified BOOLEAN DEFAULT FALSE;
