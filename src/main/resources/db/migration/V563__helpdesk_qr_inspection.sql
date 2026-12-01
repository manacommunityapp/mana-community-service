-- QR-based inspection checklist templates, instances, and tokens.
CREATE TABLE IF NOT EXISTS helpdesk_checklist_template (
    id           BIGSERIAL PRIMARY KEY,
    community_id BIGINT       NOT NULL,
    name         VARCHAR(200) NOT NULL,
    asset_id     BIGINT,
    category     VARCHAR(50),
    is_active    BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at   TIMESTAMP    NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_clt_asset FOREIGN KEY (asset_id) REFERENCES helpdesk_asset (id)
);

CREATE INDEX IF NOT EXISTS idx_clt_community ON helpdesk_checklist_template (community_id);

CREATE TABLE IF NOT EXISTS helpdesk_checklist_template_item (
    id            BIGSERIAL PRIMARY KEY,
    template_id   BIGINT       NOT NULL,
    question      VARCHAR(500) NOT NULL,
    response_type VARCHAR(20)  NOT NULL DEFAULT 'OK_FAIL',
    is_mandatory  BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order    INT          NOT NULL DEFAULT 0,

    CONSTRAINT fk_cti_template FOREIGN KEY (template_id) REFERENCES helpdesk_checklist_template (id)
);

CREATE INDEX IF NOT EXISTS idx_cti_template ON helpdesk_checklist_template_item (template_id);

CREATE TABLE IF NOT EXISTS helpdesk_inspection_checklist (
    id               BIGSERIAL PRIMARY KEY,
    community_id     BIGINT      NOT NULL,
    template_id      BIGINT      NOT NULL,
    technician_id    BIGINT,
    linked_ticket_id BIGINT,
    status           VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    started_at       TIMESTAMP,
    completed_at     TIMESTAMP,
    overall_remarks  VARCHAR(1000),
    created_at       TIMESTAMP   NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ic_template FOREIGN KEY (template_id) REFERENCES helpdesk_checklist_template (id)
);

CREATE INDEX IF NOT EXISTS idx_ic_community  ON helpdesk_inspection_checklist (community_id);
CREATE INDEX IF NOT EXISTS idx_ic_template   ON helpdesk_inspection_checklist (template_id);
CREATE INDEX IF NOT EXISTS idx_ic_technician ON helpdesk_inspection_checklist (technician_id);

CREATE TABLE IF NOT EXISTS helpdesk_checklist_item_response (
    id               BIGSERIAL PRIMARY KEY,
    checklist_id     BIGINT       NOT NULL,
    template_item_id BIGINT       NOT NULL,
    response_value   VARCHAR(500),
    passed           BOOLEAN,
    remarks          VARCHAR(1000),
    photo_url        VARCHAR(500),
    answered_at      TIMESTAMP    NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_cir_checklist FOREIGN KEY (checklist_id) REFERENCES helpdesk_inspection_checklist (id)
);

CREATE INDEX IF NOT EXISTS idx_cir_checklist ON helpdesk_checklist_item_response (checklist_id);

CREATE TABLE IF NOT EXISTS helpdesk_qr_inspection_token (
    id           BIGSERIAL PRIMARY KEY,
    token        VARCHAR(64)  NOT NULL,
    asset_id     BIGINT       NOT NULL,
    template_id  BIGINT,
    expires_at   TIMESTAMP    NOT NULL,
    used_at      TIMESTAMP,
    checklist_id BIGINT,
    created_at   TIMESTAMP    NOT NULL DEFAULT NOW(),

    CONSTRAINT uq_qr_token UNIQUE (token),
    CONSTRAINT fk_qr_asset FOREIGN KEY (asset_id) REFERENCES helpdesk_asset (id)
);

CREATE INDEX IF NOT EXISTS idx_qr_asset ON helpdesk_qr_inspection_token (asset_id);
