-- Materialized views for OLAP dashboard queries
-- Refreshed with REFRESH MATERIALIZED VIEW CONCURRENTLY every 15 minutes via scheduler
-- Raw transactional tables are never queried by dashboards — only these views are.

CREATE MATERIALIZED VIEW IF NOT EXISTS mv_community_daily_visitor_count AS
SELECT
    community_id,
    DATE(created_at)                AS day,
    COUNT(*)                        AS total_visits,
    SUM(CASE WHEN status = 'CHECKED_IN'  THEN 1 ELSE 0 END)  AS checked_in,
    SUM(CASE WHEN status = 'CHECKED_OUT' THEN 1 ELSE 0 END)  AS checked_out,
    SUM(CASE WHEN pass_type = 'DELIVERY' THEN 1 ELSE 0 END)  AS deliveries
FROM visitor_pass
WHERE created_at >= NOW() - INTERVAL '90 days'
GROUP BY community_id, DATE(created_at)
WITH DATA;

CREATE UNIQUE INDEX IF NOT EXISTS uidx_mv_community_daily_visitor
    ON mv_community_daily_visitor_count (community_id, day);

-- ─────────────────────────────────────────────────────────────────────────────
CREATE MATERIALIZED VIEW IF NOT EXISTS mv_community_monthly_revenue AS
SELECT
    community_id,
    DATE_TRUNC('month', billing_period_start) AS month,
    COUNT(*)                                   AS invoice_count,
    SUM(total_amount)                          AS gross_amount,
    SUM(total_tax)                             AS total_tax,
    SUM(CASE WHEN status = 'PAID'    THEN total_amount ELSE 0 END) AS collected,
    SUM(CASE WHEN status = 'OVERDUE' THEN total_amount ELSE 0 END) AS overdue
FROM cfbos_invoice
WHERE billing_period_start >= NOW() - INTERVAL '24 months'
GROUP BY community_id, DATE_TRUNC('month', billing_period_start)
WITH DATA;

CREATE UNIQUE INDEX IF NOT EXISTS uidx_mv_community_monthly_revenue
    ON mv_community_monthly_revenue (community_id, month);

-- ─────────────────────────────────────────────────────────────────────────────
CREATE MATERIALIZED VIEW IF NOT EXISTS mv_staff_headcount AS
SELECT
    community_id,
    category,
    COUNT(*)                                             AS total,
    SUM(CASE WHEN status = 'ACTIVE'      THEN 1 ELSE 0 END) AS active,
    SUM(CASE WHEN status = 'TERMINATED'  THEN 1 ELSE 0 END) AS terminated,
    SUM(CASE WHEN status = 'ON_LEAVE'    THEN 1 ELSE 0 END) AS on_leave
FROM staff_member
GROUP BY community_id, category
WITH DATA;

CREATE UNIQUE INDEX IF NOT EXISTS uidx_mv_staff_headcount
    ON mv_staff_headcount (community_id, category);
