-- Which accounts a society's petty cash, flat deposits and fixed deposits are posted to.
-- No row, or enabled = false, means they stay as registers only.
CREATE TABLE IF NOT EXISTS finance_posting_accounts (
    community_id         BIGINT PRIMARY KEY,
    enabled              BOOLEAN NOT NULL DEFAULT FALSE,
    posts_from           DATE,
    bank_code            VARCHAR(20),
    petty_cash_code      VARCHAR(20),
    petty_expense_code   VARCHAR(20),
    deposits_held_code   VARCHAR(20),
    deposit_income_code  VARCHAR(20),
    fixed_deposit_code   VARCHAR(20),
    interest_income_code VARCHAR(20),
    updated_by           VARCHAR(150),
    updated_at           TIMESTAMP
);
