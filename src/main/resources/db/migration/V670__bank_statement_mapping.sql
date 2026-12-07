-- Which columns of a bank's CSV statement hold what, remembered per society.
CREATE TABLE IF NOT EXISTS bank_statement_mapping (
    community_id BIGINT PRIMARY KEY,
    date_column VARCHAR(80),
    description_column VARCHAR(80),
    reference_column VARCHAR(80),
    debit_column VARCHAR(80),
    credit_column VARCHAR(80),
    amount_column VARCHAR(80),
    date_format VARCHAR(30)
);
