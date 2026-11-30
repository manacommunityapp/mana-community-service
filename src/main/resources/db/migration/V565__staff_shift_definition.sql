-- Shift punch-to-status mapping
CREATE TABLE IF NOT EXISTS staff_shift_definition (
    id                       BIGSERIAL PRIMARY KEY,
    community_id             BIGINT       NOT NULL,
    name                     VARCHAR(100) NOT NULL,
    shift_start              TIME         NOT NULL,
    shift_end                TIME         NOT NULL,
    duration_hours           DECIMAL(4,1) NOT NULL DEFAULT 8.0,
    late_threshold_minutes   INT          NOT NULL DEFAULT 15,
    absent_threshold_minutes INT          NOT NULL DEFAULT 120,
    is_active                BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at               TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_ssd_community ON staff_shift_definition (community_id);
