-- Booking a dietitian, trainer or other wellness provider from the Wellness screens. A slot can
-- be held by one booking at a time (cancelled bookings free it).
CREATE TABLE IF NOT EXISTS wellness_appointment (
    id            BIGSERIAL PRIMARY KEY,
    provider_id   BIGINT        NOT NULL,
    user_id       BIGINT        NOT NULL,
    community_id  BIGINT,
    appt_date     DATE          NOT NULL,
    time_slot     VARCHAR(5)    NOT NULL,
    session_mode  VARCHAR(20)   NOT NULL,
    fee           NUMERIC(10, 2),
    status        VARCHAR(20)   NOT NULL DEFAULT 'CONFIRMED',
    booking_ref   VARCHAR(30)   NOT NULL,
    created_at    TIMESTAMP     NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_wellness_appointment_slot
    ON wellness_appointment(provider_id, appt_date, time_slot) WHERE status <> 'CANCELLED';
CREATE INDEX IF NOT EXISTS idx_wellness_appointment_user ON wellness_appointment(user_id, appt_date);
