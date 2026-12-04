-- V590: Group Buying Extensions (Tower Group Memberships & Monthly Community Baskets)

CREATE TABLE IF NOT EXISTS buying_group_member (
    id BIGSERIAL PRIMARY KEY,
    group_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    joined_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_buying_group_member UNIQUE (group_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_bg_member_user ON buying_group_member(user_id);
CREATE INDEX IF NOT EXISTS idx_bg_member_community ON buying_group_member(community_id);

CREATE TABLE IF NOT EXISTS monthly_community_basket (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    title VARCHAR(200),
    month_label VARCHAR(40),
    category VARCHAR(80),
    tagline VARCHAR(255),
    description TEXT,
    image_url VARCHAR(500),
    items_json TEXT,
    mrp_total NUMERIC(12, 2) NOT NULL DEFAULT 0,
    group_price NUMERIC(12, 2) NOT NULL DEFAULT 0,
    total_savings NUMERIC(12, 2) NOT NULL DEFAULT 0,
    target_families INTEGER NOT NULL DEFAULT 25,
    committed_families INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL DEFAULT 'OPEN',
    delivery_date VARCHAR(40),
    cutoff_date VARCHAR(40),
    created_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITHOUT TIME ZONE DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_monthly_basket_community ON monthly_community_basket(community_id);

CREATE TABLE IF NOT EXISTS monthly_basket_subscription (
    id BIGSERIAL PRIMARY KEY,
    basket_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    subscribed_at TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_monthly_basket_sub UNIQUE (basket_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_basket_sub_user ON monthly_basket_subscription(user_id);
