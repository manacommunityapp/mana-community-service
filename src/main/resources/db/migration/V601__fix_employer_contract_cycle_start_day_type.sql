-- EmployerContract maps cycleStartDay as an integer; an earlier generated schema
-- migration created it as VARCHAR(50). Preserve numeric values and infer standard
-- cycle days from the salary-cycle enum for legacy text values.
-- Guard: skip if the column is already INTEGER (prod may have been created correctly).
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'manacommunity'
          AND table_name   = 'employer_contracts'
          AND column_name  = 'cycle_start_day'
          AND data_type    = 'character varying'
    ) THEN
        EXECUTE $ddl$
            ALTER TABLE manacommunity.employer_contracts
                ALTER COLUMN cycle_start_day TYPE INTEGER
                USING CASE
                    WHEN NULLIF(btrim(cycle_start_day), '') ~ '^[+-]?[0-9]+$'
                        THEN btrim(cycle_start_day)::INTEGER
                    WHEN substring(cycle_start_day FROM '([0-9]+)') IS NOT NULL
                        THEN substring(cycle_start_day FROM '([0-9]+)')::INTEGER
                    WHEN salary_cycle = 'TENTH_TO_TENTH'          THEN 10
                    WHEN salary_cycle = 'FIFTEENTH_TO_FIFTEENTH'   THEN 15
                    WHEN salary_cycle = 'FIRST_TO_FIRST'           THEN 1
                    ELSE 1
                END
        $ddl$;
    END IF;
END $$;
