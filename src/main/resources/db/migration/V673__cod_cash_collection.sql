-- Track Cash-on-Delivery (COD) cash collected by riders, hub hand-in reconciliation, and bank deposits.
CREATE TABLE IF NOT EXISTS manacommunity.cod_collection_record (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    order_domain VARCHAR(30) NOT NULL,
    order_id BIGINT NOT NULL,
    order_reference VARCHAR(80),
    rider_user_id BIGINT,
    rider_name VARCHAR(150),
    delivery_batch_id BIGINT,
    expected_amount NUMERIC(12,2) NOT NULL,
    collected_amount NUMERIC(12,2) NOT NULL DEFAULT 0,
    remitted_amount NUMERIC(12,2) NOT NULL DEFAULT 0,
    variance_amount NUMERIC(12,2) NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL DEFAULT 'COLLECTED_BY_RIDER',
    collected_at TIMESTAMP NOT NULL,
    remitted_at TIMESTAMP,
    verified_by VARCHAR(150),
    remittance_batch_ref VARCHAR(80),
    bank_deposit_ref VARCHAR(80),
    deposited_at TIMESTAMP,
    notes VARCHAR(300),
    CONSTRAINT uk_cod_order UNIQUE (order_domain, order_id)
);

CREATE INDEX IF NOT EXISTS idx_cod_community_status
    ON manacommunity.cod_collection_record (community_id, status);

CREATE INDEX IF NOT EXISTS idx_cod_rider_status
    ON manacommunity.cod_collection_record (community_id, rider_user_id, status);
