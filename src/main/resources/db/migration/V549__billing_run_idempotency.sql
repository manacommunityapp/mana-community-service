-- V549: Idempotency key for billing runs — prevents duplicate charges on restart.
-- Key = scheduleId_periodStart_runType (or noscheduled_periodStart_runType).

ALTER TABLE cfbos_billing_run
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(100);

CREATE UNIQUE INDEX IF NOT EXISTS uq_billing_run_idempotency
    ON cfbos_billing_run (idempotency_key)
    WHERE idempotency_key IS NOT NULL;
