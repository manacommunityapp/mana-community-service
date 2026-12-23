-- HRM statutory payroll: employee statutory/bank profile, org payroll state, PT and income-tax tables,
-- tax declarations, and payslip audit columns, plus seed rates.
-- The seeded PT slabs and income-tax slabs are the published rates as understood in Dec 2026.
-- They MUST be reviewed by a chartered accountant before payroll is run on them. They are data:
-- correct a rate with a later migration or an admin update, never in code.
-- Safe to run twice: rates already present are kept, including corrected ones.
ALTER TABLE hr_organizations
    ADD COLUMN IF NOT EXISTS payroll_state_code VARCHAR(5),
    ADD COLUMN IF NOT EXISTS pf_restrict_to_wage_ceiling BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE hr_employees
    ADD COLUMN IF NOT EXISTS gender VARCHAR(10),
    ADD COLUMN IF NOT EXISTS work_state_code VARCHAR(5),
    ADD COLUMN IF NOT EXISTS tax_regime VARCHAR(10) NOT NULL DEFAULT 'NEW',
    ADD COLUMN IF NOT EXISTS pf_applicable BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS pan_number VARCHAR(512),
    ADD COLUMN IF NOT EXISTS uan_number VARCHAR(20),
    ADD COLUMN IF NOT EXISTS esic_number VARCHAR(20),
    ADD COLUMN IF NOT EXISTS bank_account_name VARCHAR(150),
    ADD COLUMN IF NOT EXISTS bank_account_number VARCHAR(512),
    ADD COLUMN IF NOT EXISTS bank_ifsc VARCHAR(11);

ALTER TABLE hr_payslips
    ADD COLUMN IF NOT EXISTS pf_wage NUMERIC(14,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS tax_regime VARCHAR(10),
    ADD COLUMN IF NOT EXISTS projected_annual_taxable NUMERIC(14,2),
    ADD COLUMN IF NOT EXISTS projected_annual_tax NUMERIC(14,2),
    ADD COLUMN IF NOT EXISTS tds_basis VARCHAR(10),
    ADD COLUMN IF NOT EXISTS pt_basis VARCHAR(10);

CREATE TABLE IF NOT EXISTS hr_professional_tax_slabs (
    id BIGSERIAL PRIMARY KEY,
    state_code VARCHAR(5) NOT NULL,
    gender VARCHAR(10),
    min_monthly_gross NUMERIC(14,2) NOT NULL,
    max_monthly_gross NUMERIC(14,2),
    monthly_tax NUMERIC(10,2) NOT NULL,
    february_tax NUMERIC(10,2),
    effective_from DATE NOT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE INDEX IF NOT EXISTS idx_hr_pt_slabs_state ON hr_professional_tax_slabs(state_code, is_active);

CREATE TABLE IF NOT EXISTS hr_income_tax_slabs (
    id BIGSERIAL PRIMARY KEY,
    financial_year VARCHAR(7) NOT NULL,
    regime VARCHAR(10) NOT NULL,
    lower_limit NUMERIC(14,2) NOT NULL,
    upper_limit NUMERIC(14,2),
    rate NUMERIC(6,4) NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_hr_it_slabs_fy ON hr_income_tax_slabs(financial_year, regime);

CREATE TABLE IF NOT EXISTS hr_income_tax_rules (
    id BIGSERIAL PRIMARY KEY,
    financial_year VARCHAR(7) NOT NULL,
    regime VARCHAR(10) NOT NULL,
    standard_deduction NUMERIC(14,2) NOT NULL,
    rebate_income_limit NUMERIC(14,2) NOT NULL,
    rebate_max NUMERIC(14,2) NOT NULL,
    rebate_marginal_relief BOOLEAN NOT NULL DEFAULT FALSE,
    cess_rate NUMERIC(6,4) NOT NULL,
    max_80c NUMERIC(14,2),
    max_home_loan_interest NUMERIC(14,2),
    CONSTRAINT uq_hr_it_rules UNIQUE (financial_year, regime)
);

CREATE TABLE IF NOT EXISTS hr_tax_declarations (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT NOT NULL,
    employee_id BIGINT NOT NULL REFERENCES hr_employees(id),
    financial_year VARCHAR(7) NOT NULL,
    section_80c NUMERIC(14,2) DEFAULT 0,
    section_80d NUMERIC(14,2) DEFAULT 0,
    hra_exemption NUMERIC(14,2) DEFAULT 0,
    home_loan_interest NUMERIC(14,2) DEFAULT 0,
    other_deductions NUMERIC(14,2) DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP,
    CONSTRAINT uq_hr_tax_decl UNIQUE (employee_id, financial_year)
);

-- ---------------------------------------------------------------------------------------------
-- Professional tax slabs (monthly gross, both ends inclusive). Rows with NULL gender apply to
-- everyone without a gender-specific row. Tamil Nadu (half-yearly PT) is not supported yet.
-- ---------------------------------------------------------------------------------------------
INSERT INTO hr_professional_tax_slabs (state_code, gender, min_monthly_gross, max_monthly_gross, monthly_tax, february_tax, effective_from)
SELECT s.* FROM (VALUES
 ('TG', NULL::text, 0.00, 15000.00, 0.00, NULL::numeric, DATE '2025-04-01'),
 ('TG', NULL, 15000.01, 20000.00, 150.00, NULL, DATE '2025-04-01'),
 ('TG', NULL, 20000.01,     NULL, 200.00, NULL, DATE '2025-04-01'),
 ('AP', NULL,     0.00, 15000.00,   0.00, NULL, DATE '2025-04-01'),
 ('AP', NULL, 15000.01, 20000.00, 150.00, NULL, DATE '2025-04-01'),
 ('AP', NULL, 20000.01,     NULL, 200.00, NULL, DATE '2025-04-01'),
 ('KA', NULL,     0.00, 24999.99,   0.00, NULL, DATE '2025-04-01'),
 ('KA', NULL, 25000.00,     NULL, 200.00, 300.00, DATE '2025-04-01'),
 ('MH', NULL,     0.00,  7500.00,   0.00, NULL, DATE '2025-04-01'),
 ('MH', NULL,  7500.01, 10000.00, 175.00, NULL, DATE '2025-04-01'),
 ('MH', NULL, 10000.01,     NULL, 200.00, 300.00, DATE '2025-04-01'),
 ('MH', 'FEMALE',  0.00, 25000.00,   0.00, NULL, DATE '2025-04-01'),
 ('MH', 'FEMALE', 25000.01,  NULL, 200.00, 300.00, DATE '2025-04-01'),
 ('WB', NULL,     0.00, 10000.00,   0.00, NULL, DATE '2025-04-01'),
 ('WB', NULL, 10000.01, 15000.00, 110.00, NULL, DATE '2025-04-01'),
 ('WB', NULL, 15000.01, 25000.00, 130.00, NULL, DATE '2025-04-01'),
 ('WB', NULL, 25000.01, 40000.00, 150.00, NULL, DATE '2025-04-01'),
 ('WB', NULL, 40000.01,     NULL, 200.00, NULL, DATE '2025-04-01'),
 ('GJ', NULL,     0.00, 11999.99,   0.00, NULL, DATE '2025-04-01'),
 ('GJ', NULL, 12000.00,     NULL, 200.00, NULL, DATE '2025-04-01'))
 AS s(state_code, gender, min_monthly_gross, max_monthly_gross, monthly_tax, february_tax, effective_from)
WHERE NOT EXISTS (SELECT 1 FROM hr_professional_tax_slabs t WHERE t.state_code = s.state_code);

-- ---------------------------------------------------------------------------------------------
-- Income-tax slabs and rules for salaried individuals below 60. Surcharge (income above
-- Rs 50 lakh) is not applied by the payroll engine. Add each new financial year's rows before
-- its April payroll; with no rows for a year, TDS falls back to the salary structure's amount.
-- ---------------------------------------------------------------------------------------------
INSERT INTO hr_income_tax_slabs (financial_year, regime, lower_limit, upper_limit, rate)
SELECT fy, 'NEW', lower_limit, upper_limit, rate FROM (VALUES ('2025-26'), ('2026-27')) AS y(fy)
CROSS JOIN (VALUES
  (      0.00,  400000.00, 0.0000),
  ( 400000.00,  800000.00, 0.0500),
  ( 800000.00, 1200000.00, 0.1000),
  (1200000.00, 1600000.00, 0.1500),
  (1600000.00, 2000000.00, 0.2000),
  (2000000.00, 2400000.00, 0.2500),
  (2400000.00,       NULL, 0.3000)) AS s(lower_limit, upper_limit, rate)
WHERE NOT EXISTS (SELECT 1 FROM hr_income_tax_slabs t WHERE t.financial_year = fy AND t.regime = 'NEW');

INSERT INTO hr_income_tax_slabs (financial_year, regime, lower_limit, upper_limit, rate)
SELECT fy, 'OLD', lower_limit, upper_limit, rate FROM (VALUES ('2025-26'), ('2026-27')) AS y(fy)
CROSS JOIN (VALUES
  (      0.00,  250000.00, 0.0000),
  ( 250000.00,  500000.00, 0.0500),
  ( 500000.00, 1000000.00, 0.2000),
  (1000000.00,       NULL, 0.3000)) AS s(lower_limit, upper_limit, rate)
WHERE NOT EXISTS (SELECT 1 FROM hr_income_tax_slabs t WHERE t.financial_year = fy AND t.regime = 'OLD');

INSERT INTO hr_income_tax_rules (financial_year, regime, standard_deduction, rebate_income_limit, rebate_max,
                                 rebate_marginal_relief, cess_rate, max_80c, max_home_loan_interest) VALUES
 ('2025-26', 'NEW', 75000.00, 1200000.00, 60000.00, TRUE,  0.0400, NULL, NULL),
 ('2026-27', 'NEW', 75000.00, 1200000.00, 60000.00, TRUE,  0.0400, NULL, NULL),
 ('2025-26', 'OLD', 50000.00,  500000.00, 12500.00, FALSE, 0.0400, 150000.00, 200000.00),
 ('2026-27', 'OLD', 50000.00,  500000.00, 12500.00, FALSE, 0.0400, 150000.00, 200000.00)
ON CONFLICT (financial_year, regime) DO NOTHING;
