-- Bank reconciliation header and statement lines.
CREATE TABLE IF NOT EXISTS cfbos_bank_reconciliation (
    id                        BIGINT AUTO_INCREMENT PRIMARY KEY,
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
    completed_at              DATETIME(6),
    created_by                BIGINT,
    created_at                DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at                DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),

    CONSTRAINT uq_br_account_period UNIQUE (bank_account_id, period_start, period_end),
    CONSTRAINT fk_br_bank_account   FOREIGN KEY (bank_account_id) REFERENCES cfbos_account (id)
);

CREATE TABLE IF NOT EXISTS cfbos_bank_reconciliation_line (
    id                      BIGINT AUTO_INCREMENT PRIMARY KEY,
    reconciliation_id       BIGINT         NOT NULL,
    transaction_ref         VARCHAR(100),
    transaction_date        DATE           NOT NULL,
    amount                  DECIMAL(18, 2) NOT NULL,
    description             VARCHAR(500),
    matched_journal_entry_id BIGINT,
    status                  VARCHAR(20)    NOT NULL DEFAULT 'UNMATCHED',
    exception_note          VARCHAR(500),
    created_at              DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at              DATETIME(6)    NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),

    INDEX idx_brl_reconciliation (reconciliation_id),
    INDEX idx_brl_journal_entry  (matched_journal_entry_id),

    CONSTRAINT fk_brl_reconciliation FOREIGN KEY (reconciliation_id) REFERENCES cfbos_bank_reconciliation (id)
);
