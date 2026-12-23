-- Old anonymous votes cannot be attributed retroactively. Retain their totals
-- separately and record only the creator whose initial interest is known.
ALTER TABLE manacommunity.group_buy_demand
    ADD COLUMN legacy_upvotes_count integer NOT NULL DEFAULT 0
    CHECK (legacy_upvotes_count >= 0);

CREATE TABLE manacommunity.group_buy_demand_votes (
    demand_id bigint NOT NULL REFERENCES manacommunity.group_buy_demand(id) ON DELETE CASCADE,
    user_id bigint NOT NULL REFERENCES manacommunity.app_user(id),
    voted_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (demand_id, user_id)
);
CREATE INDEX idx_group_buy_demand_votes_user ON manacommunity.group_buy_demand_votes(user_id);

INSERT INTO manacommunity.group_buy_demand_votes(demand_id, user_id)
SELECT id, created_by_user_id FROM manacommunity.group_buy_demand;

UPDATE manacommunity.group_buy_demand
SET legacy_upvotes_count = GREATEST(upvotes_count - 1, 0),
    upvotes_count = GREATEST(upvotes_count, 1),
    interested_residents = GREATEST(interested_residents, 1);
