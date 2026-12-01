-- V551: Durable gateway webhook inbox.
-- A webhook is acknowledged after a durable INSERT; processing is async and idempotent.
-- (gateway, account_id, event_id) is unique so duplicate deliveries are a no-op.

CREATE TABLE IF NOT EXISTS gateway_webhook_inbox (
    id              BIGSERIAL    PRIMARY KEY,
    gateway         VARCHAR(20)  NOT NULL,
    account_id      VARCHAR(50)  NOT NULL,
    event_id        VARCHAR(100) NOT NULL,
    event_type      VARCHAR(80)  NOT NULL,
    payload         TEXT         NOT NULL,
    status          VARCHAR(20)  NOT NULL DEFAULT 'RECEIVED',
    error_message   TEXT,
    retry_count     INT          NOT NULL DEFAULT 0,
    received_at     TIMESTAMP    NOT NULL DEFAULT NOW(),
    processed_at    TIMESTAMP,
    CONSTRAINT uq_webhook_inbox_event UNIQUE (gateway, account_id, event_id)
);

CREATE INDEX IF NOT EXISTS idx_webhook_inbox_status     ON gateway_webhook_inbox (status);
CREATE INDEX IF NOT EXISTS idx_webhook_inbox_received   ON gateway_webhook_inbox (received_at DESC);
CREATE INDEX IF NOT EXISTS idx_webhook_inbox_gateway    ON gateway_webhook_inbox (gateway, account_id);
