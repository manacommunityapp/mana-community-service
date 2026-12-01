-- Vendor maps both contract dates as LocalDate. Older/generated table layouts may
-- omit these fields or define them as text, so ensure DATE columns for Hibernate.
ALTER TABLE manacommunity.vendors
    ADD COLUMN IF NOT EXISTS contract_start_date DATE;

ALTER TABLE manacommunity.vendors
    ADD COLUMN IF NOT EXISTS contract_end_date DATE;

ALTER TABLE manacommunity.vendors
    ALTER COLUMN contract_start_date TYPE DATE
    USING NULLIF(btrim(contract_start_date::TEXT), '')::DATE;

ALTER TABLE manacommunity.vendors
    ALTER COLUMN contract_end_date TYPE DATE
    USING NULLIF(btrim(contract_end_date::TEXT), '')::DATE;
