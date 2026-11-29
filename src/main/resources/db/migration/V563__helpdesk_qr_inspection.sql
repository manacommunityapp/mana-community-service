-- QR-based inspection checklist templates, instances, and tokens.
CREATE TABLE IF NOT EXISTS helpdesk_checklist_template (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    community_id BIGINT       NOT NULL,
    name         VARCHAR(200) NOT NULL,
    asset_id     BIGINT,
    category     VARCHAR(50),
    is_active    BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at   DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at   DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),

    INDEX idx_clt_community (community_id),
    CONSTRAINT fk_clt_asset FOREIGN KEY (asset_id) REFERENCES helpdesk_asset (id)
);

CREATE TABLE IF NOT EXISTS helpdesk_checklist_template_item (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    template_id   BIGINT       NOT NULL,
    question      VARCHAR(500) NOT NULL,
    response_type VARCHAR(20)  NOT NULL DEFAULT 'OK_FAIL',
    is_mandatory  BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order    INT          NOT NULL DEFAULT 0,

    INDEX idx_cti_template (template_id),
    CONSTRAINT fk_cti_template FOREIGN KEY (template_id) REFERENCES helpdesk_checklist_template (id)
);

CREATE TABLE IF NOT EXISTS helpdesk_inspection_checklist (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    community_id     BIGINT      NOT NULL,
    template_id      BIGINT      NOT NULL,
    technician_id    BIGINT,
    linked_ticket_id BIGINT,
    status           VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    started_at       DATETIME(6),
    completed_at     DATETIME(6),
    overall_remarks  VARCHAR(1000),
    created_at       DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    INDEX idx_ic_community  (community_id),
    INDEX idx_ic_template   (template_id),
    INDEX idx_ic_technician (technician_id),
    CONSTRAINT fk_ic_template FOREIGN KEY (template_id) REFERENCES helpdesk_checklist_template (id)
);

CREATE TABLE IF NOT EXISTS helpdesk_checklist_item_response (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    checklist_id     BIGINT       NOT NULL,
    template_item_id BIGINT       NOT NULL,
    response_value   VARCHAR(500),
    passed           BOOLEAN,
    remarks          VARCHAR(1000),
    photo_url        VARCHAR(500),
    answered_at      DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    INDEX idx_cir_checklist (checklist_id),
    CONSTRAINT fk_cir_checklist FOREIGN KEY (checklist_id) REFERENCES helpdesk_inspection_checklist (id)
);

CREATE TABLE IF NOT EXISTS helpdesk_qr_inspection_token (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    token        VARCHAR(64)  NOT NULL,
    asset_id     BIGINT       NOT NULL,
    template_id  BIGINT,
    expires_at   DATETIME(6)  NOT NULL,
    used_at      DATETIME(6),
    checklist_id BIGINT,
    created_at   DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),

    UNIQUE INDEX idx_qr_token (token),
    INDEX        idx_qr_asset (asset_id),
    CONSTRAINT fk_qr_asset FOREIGN KEY (asset_id) REFERENCES helpdesk_asset (id)
);
