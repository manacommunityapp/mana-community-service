-- Asset registry with warranty tracking and Annual Maintenance Contracts.
CREATE TABLE IF NOT EXISTS helpdesk_asset (
    id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
    community_id         BIGINT         NOT NULL,
    asset_tag            VARCHAR(50)    NOT NULL,
    name                 VARCHAR(200)   NOT NULL,
    category             VARCHAR(50),
    location             VARCHAR(100),
    make                 VARCHAR(100),
    model                VARCHAR(100),
    serial_number        VARCHAR(100),
    purchase_date        DATE,
    purchase_cost        DECIMAL(18, 2),
    warranty_expiry_date DATE,
    warranty_vendor      VARCHAR(200),
    warranty_contact     VARCHAR(100),
    status               VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE',
    notes                VARCHAR(1000),
    created_at           DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at           DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),

    INDEX idx_asset_community (community_id),
    UNIQUE INDEX idx_asset_tag (asset_tag)
);

CREATE TABLE IF NOT EXISTS helpdesk_asset_amc (
    id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
    asset_id              BIGINT         NOT NULL,
    vendor_name           VARCHAR(200)   NOT NULL,
    vendor_contact        VARCHAR(100),
    contract_number       VARCHAR(100),
    contract_start        DATE           NOT NULL,
    contract_end          DATE           NOT NULL,
    annual_cost           DECIMAL(18, 2),
    renewal_reminder_days INT            NOT NULL DEFAULT 30,
    status                VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE',
    notes                 VARCHAR(1000),
    created_at            DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at            DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),

    INDEX idx_amc_asset (asset_id),
    CONSTRAINT fk_amc_asset FOREIGN KEY (asset_id) REFERENCES helpdesk_asset (id)
);
