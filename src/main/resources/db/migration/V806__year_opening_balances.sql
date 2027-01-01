-- What each account held at the start of a year, kept when the year is closed so that its reports stay as they were.
CREATE TABLE IF NOT EXISTS manacommunity.cfbos_year_opening_balance (
    id             BIGSERIAL PRIMARY KEY,
    fiscal_year_id BIGINT        NOT NULL,
    account_id     BIGINT        NOT NULL,
    amount         NUMERIC(18,2) NOT NULL,
    CONSTRAINT uq_cfbos_year_opening_balance UNIQUE (fiscal_year_id, account_id)
);
