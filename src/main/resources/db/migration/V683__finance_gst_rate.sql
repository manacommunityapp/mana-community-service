-- GST rates a society sets for itself, each taking effect from a date.
CREATE TABLE IF NOT EXISTS finance_gst_rate (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    effective_from DATE NOT NULL,
    exemption_limit NUMERIC(12, 2) NOT NULL,
    maintenance_rate NUMERIC(5, 2) NOT NULL,
    sinking_fund_rate NUMERIC(5, 2) NOT NULL,
    parking_rate NUMERIC(5, 2) NOT NULL,
    water_rate NUMERIC(5, 2) NOT NULL,
    other_rate NUMERIC(5, 2) NOT NULL,
    penalty_rate NUMERIC(5, 2) NOT NULL,
    updated_by BIGINT,
    updated_at TIMESTAMP NOT NULL,
    CONSTRAINT uq_finance_gst_rate UNIQUE (community_id, effective_from)
);
