-- Old anonymous votes cannot be attributed retroactively. Retain their totals
-- separately and record only the creator whose initial interest is known.
-- Safe to run twice: anonymous votes are always the total minus the recorded votes.
ALTER TABLE manacommunity.group_buy_demand
    ADD COLUMN IF NOT EXISTS legacy_upvotes_count integer NOT NULL DEFAULT 0
    CHECK (legacy_upvotes_count >= 0);

CREATE TABLE IF NOT EXISTS manacommunity.group_buy_demand_votes (
    demand_id bigint NOT NULL REFERENCES manacommunity.group_buy_demand(id) ON DELETE CASCADE,
    user_id bigint NOT NULL REFERENCES manacommunity.app_user(id),
    voted_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (demand_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_group_buy_demand_votes_user ON manacommunity.group_buy_demand_votes(user_id);

INSERT INTO manacommunity.group_buy_demand_votes(demand_id, user_id)
SELECT id, created_by_user_id FROM manacommunity.group_buy_demand
ON CONFLICT (demand_id, user_id) DO NOTHING;

UPDATE manacommunity.group_buy_demand d
SET legacy_upvotes_count = GREATEST(d.upvotes_count - v.votes, 0),
    upvotes_count = GREATEST(d.upvotes_count, v.votes),
    interested_residents = GREATEST(d.interested_residents, 1)
FROM (SELECT demand_id, count(*)::integer AS votes
      FROM manacommunity.group_buy_demand_votes GROUP BY demand_id) v
WHERE v.demand_id = d.id;
