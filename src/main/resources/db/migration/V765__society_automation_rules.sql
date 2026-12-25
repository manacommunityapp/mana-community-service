-- Built-in society rules: overdue maintenance reminders and visitor-overstay alerts, set per society.
CREATE TABLE IF NOT EXISTS society_automation_settings (
    community_id             BIGINT     PRIMARY KEY,
    dues_reminder_enabled    BOOLEAN    NOT NULL DEFAULT TRUE,
    dues_reminder_days_after INT        NOT NULL DEFAULT 3,
    dues_reminder_every_days INT        NOT NULL DEFAULT 7,
    overstay_enabled         BOOLEAN    NOT NULL DEFAULT TRUE,
    overstay_hours           INT        NOT NULL DEFAULT 3,
    last_dues_run_at         TIMESTAMP,
    last_dues_sent           INT        NOT NULL DEFAULT 0,
    last_overstay_run_at     TIMESTAMP,
    last_overstay_alerts     INT        NOT NULL DEFAULT 0,
    updated_by               BIGINT,
    updated_at               TIMESTAMP  NOT NULL DEFAULT NOW()
);

-- So a bill is reminded at most once per period and a visit alerted only once.
ALTER TABLE invoice ADD COLUMN IF NOT EXISTS last_reminder_at TIMESTAMP;
ALTER TABLE visitor_pass ADD COLUMN IF NOT EXISTS overstay_alerted_at TIMESTAMP;
