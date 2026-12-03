-- Performance: composite indexes for high-traffic query patterns
-- Created alongside the caching/routing architecture (V587)
-- Note: use "CREATE INDEX IF NOT EXISTS CONCURRENTLY" manually in production when running
--       against a live database to avoid table locks.

-- visitor_pass: gate-scan and dashboard queries
CREATE INDEX IF NOT EXISTS idx_visitor_pass_community_status_created
    ON visitor_pass (community_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_visitor_pass_community_expected
    ON visitor_pass (community_id, expected_at)
    WHERE status IN ('APPROVED', 'EXPECTED');

CREATE INDEX IF NOT EXISTS idx_visitor_pass_resident_status
    ON visitor_pass (resident_id, status, created_at DESC);

-- notification_outbox: scheduler priority lanes
CREATE INDEX IF NOT EXISTS idx_notification_outbox_status_priority_attempt
    ON notification_outbox (status, priority, next_attempt_at NULLS FIRST, created_at)
    WHERE status = 'QUEUED';

CREATE INDEX IF NOT EXISTS idx_notification_outbox_recipient_created
    ON notification_outbox (recipient_id, created_at DESC)
    WHERE status = 'QUEUED';

-- chat_message: conversation history paging (most recent first)
CREATE INDEX IF NOT EXISTS idx_chat_message_conversation_ts
    ON chat_message (conversation_id, timestamp DESC)
    WHERE is_deleted = FALSE;

-- in_app_notification: unread count per user
CREATE INDEX IF NOT EXISTS idx_in_app_notification_recipient_unread
    ON in_app_notification (recipient_id, is_read, created_at DESC)
    WHERE is_read = FALSE;

-- cfbos_invoice: month-end billing dashboard
CREATE INDEX IF NOT EXISTS idx_cfbos_invoice_community_period
    ON cfbos_invoice (community_id, billing_period_start DESC, status);

-- app_user: resident directory lookup
CREATE INDEX IF NOT EXISTS idx_app_user_community_active
    ON app_user (community_id, is_active, full_name);
