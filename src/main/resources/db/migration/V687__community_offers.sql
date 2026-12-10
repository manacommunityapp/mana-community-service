-- Local business deals: businesses, offers, vouchers, coupons and group buys.
CREATE TABLE IF NOT EXISTS co_business (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(160) NOT NULL,
    category_code VARCHAR(30) NOT NULL,
    tagline VARCHAR(200),
    description VARCHAR(2000),
    address VARCHAR(300),
    phone VARCHAR(20),
    opening_hours VARCHAR(120),
    society_discount VARCHAR(120),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_co_business_community ON co_business (community_id);

CREATE TABLE IF NOT EXISTS co_offer (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    business_id BIGINT NOT NULL REFERENCES co_business(id),
    title VARCHAR(160) NOT NULL,
    tagline VARCHAR(200),
    description VARCHAR(2000),
    deal_type VARCHAR(30) NOT NULL,
    discount_percentage NUMERIC(5, 2),
    original_price NUMERIC(12, 2),
    community_price NUMERIC(12, 2),
    valid_until DATE NOT NULL,
    max_claims INT,
    terms VARCHAR(2000),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_co_offer_community ON co_offer (community_id);

CREATE TABLE IF NOT EXISTS co_claim (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    offer_id BIGINT NOT NULL REFERENCES co_offer(id),
    user_id BIGINT NOT NULL,
    voucher_code VARCHAR(20) NOT NULL UNIQUE,
    counter_pin VARCHAR(6) NOT NULL,
    claimed_at TIMESTAMP NOT NULL,
    redeemed_at TIMESTAMP,
    redeemed_by BIGINT,
    CONSTRAINT uq_co_claim_offer_user UNIQUE (offer_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_co_claim_user ON co_claim (user_id, community_id);

CREATE TABLE IF NOT EXISTS co_coupon (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    business_id BIGINT REFERENCES co_business(id),
    code VARCHAR(30) NOT NULL,
    title VARCHAR(160) NOT NULL,
    discount_type VARCHAR(20) NOT NULL,
    discount_value NUMERIC(12, 2) NOT NULL,
    min_order NUMERIC(12, 2),
    max_discount NUMERIC(12, 2),
    valid_until DATE NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uq_co_coupon_code UNIQUE (community_id, code)
);

CREATE TABLE IF NOT EXISTS co_demand_pool (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL,
    category VARCHAR(40),
    target_product VARCHAR(200) NOT NULL,
    description VARCHAR(1000),
    regular_price NUMERIC(12, 2) NOT NULL,
    discounted_price NUMERIC(12, 2) NOT NULL,
    target_count INT NOT NULL,
    deadline DATE NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_co_demand_pool_community ON co_demand_pool (community_id);

CREATE TABLE IF NOT EXISTS co_demand_supporter (
    id BIGSERIAL PRIMARY KEY,
    pool_id BIGINT NOT NULL REFERENCES co_demand_pool(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL,
    CONSTRAINT uq_co_demand_supporter UNIQUE (pool_id, user_id)
);
