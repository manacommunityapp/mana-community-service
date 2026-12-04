CREATE TABLE IF NOT EXISTS governance_proposal_support (
    id BIGSERIAL PRIMARY KEY,
    proposal_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_gov_proposal_support_user UNIQUE (proposal_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_gov_proposal_support_proposal
    ON governance_proposal_support (proposal_id);
