-- Supports the tenant-scoped admin dashboard aggregates and paged privacy queue.
CREATE INDEX IF NOT EXISTS idx_app_user_community_created
    ON manacommunity.app_user (community_id, created_at);

CREATE INDEX IF NOT EXISTS idx_resource_booking_community_date_status
    ON manacommunity.resource_booking (community_id, booking_date, status);

CREATE INDEX IF NOT EXISTS idx_dpdp_drr_community_created
    ON manacommunity.dpdp_data_rights_requests (community_id, created_at DESC, id DESC);

CREATE INDEX IF NOT EXISTS idx_dpdp_drr_community_status_created
    ON manacommunity.dpdp_data_rights_requests (community_id, status, created_at DESC, id DESC);
