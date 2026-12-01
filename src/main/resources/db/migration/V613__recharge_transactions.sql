-- V613: Persistent Recharge Transactions Lifecycle & History

CREATE TABLE IF NOT EXISTS recharge_transaction (
    id BIGSERIAL PRIMARY KEY,
    transaction_id VARCHAR(64) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    community_id BIGINT,
    mobile_number VARCHAR(20) NOT NULL,
    operator_id VARCHAR(40) NOT NULL,
    circle VARCHAR(80),
    plan_id VARCHAR(64) NOT NULL,
    plan_description VARCHAR(255),
    recharge_type VARCHAR(20) NOT NULL DEFAULT 'PREPAID',
    amount NUMERIC(12, 2) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    payment_reference VARCHAR(120),
    operator_reference VARCHAR(120),
    failure_reason VARCHAR(255),
    verified_at TIMESTAMP WITHOUT TIME ZONE,
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITHOUT TIME ZONE DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_recharge_txn_user ON recharge_transaction(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_recharge_txn_community ON recharge_transaction(community_id);
