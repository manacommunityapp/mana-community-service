-- Finance reports emailed to a member of the society's finance office every week or month.
CREATE TABLE IF NOT EXISTS finance_report_schedule (
    id           BIGSERIAL PRIMARY KEY,
    community_id BIGINT       NOT NULL,
    report       VARCHAR(30)  NOT NULL,
    frequency    VARCHAR(10)  NOT NULL,
    recipient_id BIGINT       NOT NULL,
    next_send_on DATE         NOT NULL,
    last_sent_on DATE,
    problem      VARCHAR(300),
    created_by   VARCHAR(150),
    created_at   TIMESTAMP    NOT NULL,
    CONSTRAINT uk_finance_report_schedule UNIQUE (community_id, report, recipient_id)
);

CREATE INDEX IF NOT EXISTS idx_finance_report_schedule_due ON finance_report_schedule (next_send_on);
