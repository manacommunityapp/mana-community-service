-- Education P1 gaps (Vikku parity): vendors, purchase requests with approval, asset register and asset maintenance.

CREATE TABLE IF NOT EXISTS manacommunity.education_vendors (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    name VARCHAR(160) NOT NULL,
    contact_name VARCHAR(120),
    phone VARCHAR(30),
    email VARCHAR(180),
    gst_number VARCHAR(20),
    address VARCHAR(300),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_vendor_name UNIQUE (institution_id, name),
    CONSTRAINT uq_edu_vendor_scope UNIQUE (id, institution_id, community_id),
    CONSTRAINT fk_edu_vendor_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS manacommunity.education_purchase_requests (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    request_no VARCHAR(40) NOT NULL,
    title VARCHAR(200) NOT NULL,
    vendor_id BIGINT,
    status VARCHAR(12) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT','SUBMITTED','APPROVED','REJECTED','ORDERED','RECEIVED','CANCELLED')),
    needed_by DATE,
    justification VARCHAR(600),
    total_estimate NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (total_estimate >= 0),
    requested_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    decided_by BIGINT REFERENCES manacommunity.app_user(id),
    decided_at TIMESTAMPTZ,
    decision_note VARCHAR(500),
    ordered_at TIMESTAMPTZ,
    received_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_pr_no UNIQUE (institution_id, request_no),
    CONSTRAINT uq_edu_pr_scope UNIQUE (id, institution_id, community_id),
    CONSTRAINT fk_edu_pr_vendor FOREIGN KEY (vendor_id, institution_id, community_id)
        REFERENCES manacommunity.education_vendors(id, institution_id, community_id),
    CONSTRAINT fk_edu_pr_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_pr_status ON manacommunity.education_purchase_requests (institution_id, community_id, status, created_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.education_purchase_request_lines (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    request_id BIGINT NOT NULL,
    inventory_item_id BIGINT REFERENCES manacommunity.education_campus_inventory(id),
    description VARCHAR(240) NOT NULL,
    quantity NUMERIC(14,3) NOT NULL CHECK (quantity > 0),
    unit_price NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK (unit_price >= 0),
    received_quantity NUMERIC(14,3) NOT NULL DEFAULT 0 CHECK (received_quantity >= 0),
    CONSTRAINT fk_edu_pr_line_request FOREIGN KEY (request_id, institution_id, community_id)
        REFERENCES manacommunity.education_purchase_requests(id, institution_id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_pr_line_request ON manacommunity.education_purchase_request_lines (request_id);

CREATE TABLE IF NOT EXISTS manacommunity.education_assets (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    branch_id BIGINT,
    asset_tag VARCHAR(60) NOT NULL,
    name VARCHAR(180) NOT NULL,
    category VARCHAR(100),
    location VARCHAR(160),
    purchase_date DATE,
    purchase_cost NUMERIC(14,2) CHECK (purchase_cost IS NULL OR purchase_cost >= 0),
    vendor_id BIGINT,
    warranty_until DATE,
    status VARCHAR(18) NOT NULL DEFAULT 'IN_USE' CHECK (status IN ('IN_USE','IN_STORE','UNDER_MAINTENANCE','RETIRED')),
    assigned_to_user_id BIGINT REFERENCES manacommunity.app_user(id),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_asset_tag UNIQUE (institution_id, asset_tag),
    CONSTRAINT uq_edu_asset_scope UNIQUE (id, institution_id, community_id),
    CONSTRAINT fk_edu_asset_vendor FOREIGN KEY (vendor_id, institution_id, community_id)
        REFERENCES manacommunity.education_vendors(id, institution_id, community_id),
    CONSTRAINT fk_edu_asset_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_asset_status ON manacommunity.education_assets (institution_id, community_id, status);

CREATE TABLE IF NOT EXISTS manacommunity.education_asset_maintenance (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    asset_id BIGINT NOT NULL,
    kind VARCHAR(12) NOT NULL DEFAULT 'PREVENTIVE' CHECK (kind IN ('PREVENTIVE','REPAIR','CALIBRATION','OTHER')),
    scheduled_on DATE NOT NULL,
    completed_on DATE,
    status VARCHAR(10) NOT NULL DEFAULT 'SCHEDULED' CHECK (status IN ('SCHEDULED','COMPLETED','CANCELLED')),
    cost NUMERIC(12,2) CHECK (cost IS NULL OR cost >= 0),
    vendor_id BIGINT,
    description VARCHAR(500),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_asset_maint_asset FOREIGN KEY (asset_id, institution_id, community_id)
        REFERENCES manacommunity.education_assets(id, institution_id, community_id) ON DELETE CASCADE,
    CONSTRAINT fk_edu_asset_maint_vendor FOREIGN KEY (vendor_id, institution_id, community_id)
        REFERENCES manacommunity.education_vendors(id, institution_id, community_id)
);
CREATE INDEX IF NOT EXISTS idx_edu_asset_maint_due ON manacommunity.education_asset_maintenance (institution_id, community_id, scheduled_on) WHERE status = 'SCHEDULED';

DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_vendors', 'education_purchase_requests', 'education_purchase_request_lines',
        'education_assets', 'education_asset_maintenance'
    ] LOOP
        EXECUTE format('ALTER TABLE manacommunity.%I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.%I', tbl);
        EXECUTE format(
            'CREATE POLICY tenant_community_isolation_policy ON manacommunity.%I '
            || 'USING (community_id = manacommunity.current_tenant_community_id()) '
            || 'WITH CHECK (community_id = manacommunity.current_tenant_community_id())',
            tbl);
    END LOOP;
END $$;
