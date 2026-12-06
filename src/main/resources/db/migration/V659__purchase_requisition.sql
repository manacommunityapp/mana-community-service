-- A request to buy something, approved level by level before a purchase order is raised.
CREATE TABLE IF NOT EXISTS purchase_requisition (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    department VARCHAR(80),
    justification VARCHAR(1000),
    estimated_amount NUMERIC(14,2) NOT NULL,
    status VARCHAR(20) NOT NULL,
    levels_required INTEGER NOT NULL,
    requested_by BIGINT NOT NULL,
    requested_by_name VARCHAR(150),
    requested_at TIMESTAMP NOT NULL,
    purchase_order_id BIGINT,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_purchase_requisition_community ON purchase_requisition (community_id, status);

CREATE TABLE IF NOT EXISTS purchase_requisition_item (
    requisition_id BIGINT NOT NULL REFERENCES purchase_requisition (id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    description VARCHAR(300) NOT NULL,
    quantity INTEGER NOT NULL,
    unit VARCHAR(20),
    estimated_rate NUMERIC(12,2) NOT NULL,
    PRIMARY KEY (requisition_id, position)
);

CREATE TABLE IF NOT EXISTS purchase_requisition_decision (
    requisition_id BIGINT NOT NULL REFERENCES purchase_requisition (id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    approver_id BIGINT NOT NULL,
    approver_name VARCHAR(150),
    approved BOOLEAN NOT NULL,
    comment VARCHAR(500),
    decided_at TIMESTAMP NOT NULL,
    PRIMARY KEY (requisition_id, position)
);
