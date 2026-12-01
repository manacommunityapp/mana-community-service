CREATE TABLE IF NOT EXISTS staff_document (
    id                    BIGSERIAL PRIMARY KEY,
    staff_id              BIGINT       NOT NULL,
    community_id          BIGINT       NOT NULL,
    document_type         VARCHAR(40)  NOT NULL,
    issued_date           DATE,
    expiry_date           DATE,
    verified_by           BIGINT,
    verified_at           TIMESTAMP,
    document_url          VARCHAR(500),
    status                VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    uploaded_at           TIMESTAMP    NOT NULL DEFAULT NOW(),
    expiry_alert_sent_30d BOOLEAN      NOT NULL DEFAULT FALSE,
    expiry_alert_sent_7d  BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_sd_staff      ON staff_document (staff_id, status);
CREATE INDEX IF NOT EXISTS idx_sd_expiry     ON staff_document (expiry_date, status);
CREATE INDEX IF NOT EXISTS idx_sd_type_staff ON staff_document (staff_id, document_type, status);
