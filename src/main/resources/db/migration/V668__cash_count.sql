-- Cash counted in the box, against what the books say.
CREATE TABLE IF NOT EXISTS cash_count (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    counted_at TIMESTAMP NOT NULL,
    counted NUMERIC(14,2) NOT NULL,
    book_balance NUMERIC(14,2) NOT NULL,
    difference NUMERIC(14,2) NOT NULL,
    note VARCHAR(300),
    counted_by VARCHAR(150)
);
CREATE INDEX IF NOT EXISTS idx_cash_count_scope ON cash_count (community_id, counted_at);
