CREATE TABLE IF NOT EXISTS staff_attendance_anomaly (
    id                  BIGSERIAL PRIMARY KEY,
    staff_id            BIGINT       NOT NULL,
    community_id        BIGINT       NOT NULL,
    anomaly_type        VARCHAR(50)  NOT NULL,
    severity            VARCHAR(10)  NOT NULL DEFAULT 'MEDIUM',
    details             VARCHAR(1000),
    attendance_punch_id BIGINT,
    status              VARCHAR(20)  NOT NULL DEFAULT 'FLAGGED',
    flagged_at          TIMESTAMP    NOT NULL DEFAULT NOW(),
    reviewed_at         TIMESTAMP,
    reviewed_by         BIGINT
);

CREATE INDEX IF NOT EXISTS idx_saa_community_status ON staff_attendance_anomaly (community_id, status);
CREATE INDEX IF NOT EXISTS idx_saa_staff            ON staff_attendance_anomaly (staff_id);
CREATE INDEX IF NOT EXISTS idx_saa_type             ON staff_attendance_anomaly (staff_id, anomaly_type);
