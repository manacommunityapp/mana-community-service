-- Bank reconciliation header and statement lines.
CREATE TABLE IF NOT EXISTS cfbos_bank_reconciliation (
    id                        BIGSERIAL PRIMARY KEY,
    bank_account_id           BIGINT         NOT NULL,
    community_id              BIGINT,
    period_start              DATE           NOT NULL,
    period_end                DATE           NOT NULL,
    opening_balance           DECIMAL(18, 2) NOT NULL DEFAULT 0,
    closing_balance_per_bank  DECIMAL(18, 2) NOT NULL DEFAULT 0,
    closing_balance_per_books DECIMAL(18, 2),
    unreconciled_difference   DECIMAL(18, 2) DEFAULT 0,
    status                    VARCHAR(20)    NOT NULL DEFAULT 'DRAFT',
    completed_by              BIGINT,
    completed_at              TIMESTAMP,
    created_by                BIGINT,
    created_at                TIMESTAMP      NOT NULL DEFAULT NOW(),
    updated_at                TIMESTAMP      NOT NULL DEFAULT NOW(),

    CONSTRAINT uq_br_account_period UNIQUE (bank_account_id, period_start, period_end)
);

CREATE TABLE IF NOT EXISTS cfbos_bank_reconciliation_line (
    id                       BIGSERIAL PRIMARY KEY,
    reconciliation_id        BIGINT         NOT NULL,
    transaction_ref          VARCHAR(100),
    transaction_date         DATE           NOT NULL,
    amount                   DECIMAL(18, 2) NOT NULL,
    description              VARCHAR(500),
    matched_journal_entry_id BIGINT,
    status                   VARCHAR(20)    NOT NULL DEFAULT 'UNMATCHED',
    exception_note           VARCHAR(500),
    created_at               TIMESTAMP      NOT NULL DEFAULT NOW(),
    updated_at               TIMESTAMP      NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_brl_reconciliation FOREIGN KEY (reconciliation_id) REFERENCES cfbos_bank_reconciliation (id)
);

CREATE INDEX IF NOT EXISTS idx_brl_reconciliation ON cfbos_bank_reconciliation_line (reconciliation_id);
CREATE INDEX IF NOT EXISTS idx_brl_journal_entry  ON cfbos_bank_reconciliation_line (matched_journal_entry_id);
