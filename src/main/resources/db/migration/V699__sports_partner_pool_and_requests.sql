-- V699: Partner pool opt-in columns on sports_event_registration and sports_partner_request table
ALTER TABLE manacommunity.sports_event_registration
    ADD COLUMN IF NOT EXISTS looking_for_partner BOOLEAN DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS partner_search_updated_at TIMESTAMP;

CREATE INDEX IF NOT EXISTS idx_sports_event_reg_looking_for_partner
    ON manacommunity.sports_event_registration (event_id, looking_for_partner)
    WHERE looking_for_partner = TRUE;

CREATE TABLE IF NOT EXISTS manacommunity.sports_partner_request (
    id                         BIGSERIAL PRIMARY KEY,
    event_id                   BIGINT REFERENCES manacommunity.sports_event(id) ON DELETE CASCADE,
    community_id               BIGINT REFERENCES manacommunity.community(id) ON DELETE CASCADE,
    target_registration_id     BIGINT NOT NULL REFERENCES manacommunity.sports_event_registration(id) ON DELETE CASCADE,
    requester_user_id          BIGINT REFERENCES manacommunity.app_user(id),
    requester_family_member_id BIGINT REFERENCES manacommunity.family_members(id),
    message                    VARCHAR(500),
    status                     VARCHAR(20) DEFAULT 'REQUESTED',
    decline_reason             VARCHAR(500),
    created_at                 TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    responded_at               TIMESTAMP,
    expires_at                 TIMESTAMP,
    responded_by_user_id       BIGINT REFERENCES manacommunity.app_user(id)
);

CREATE INDEX IF NOT EXISTS idx_sports_partner_req_event
    ON manacommunity.sports_partner_request (event_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_sports_partner_req_target_status
    ON manacommunity.sports_partner_request (target_registration_id, status);

CREATE INDEX IF NOT EXISTS idx_sports_partner_req_requester
    ON manacommunity.sports_partner_request (requester_user_id, status);

CREATE INDEX IF NOT EXISTS idx_sports_partner_req_community
    ON manacommunity.sports_partner_request (community_id);
