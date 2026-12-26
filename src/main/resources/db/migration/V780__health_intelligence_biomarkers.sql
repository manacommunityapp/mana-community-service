-- V780: Mana Health Intelligence — Biomarker Catalog, Report Extractions,
-- Structured Biomarker Observations, Medications & Supplements,
-- Granular Record Consent Grants, and AI Health Assistant Sessions.

CREATE SCHEMA IF NOT EXISTS manacommunity;

-- 1. Canonical Biomarker Definitions (LOINC-aligned metadata catalog)
CREATE TABLE IF NOT EXISTS manacommunity.biomarker_definition (
    id                  BIGSERIAL PRIMARY KEY,
    code                VARCHAR(64)  NOT NULL UNIQUE,
    name                VARCHAR(150) NOT NULL,
    aliases             TEXT,
    category            VARCHAR(40)  NOT NULL,
    default_unit        VARCHAR(32)  NOT NULL,
    fhir_loinc_code     VARCHAR(32),
    educational_summary TEXT,
    is_active           BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at          TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_biomarker_def_cat ON manacommunity.biomarker_definition(category, is_active);

-- 2. Biomarker Reference Ranges (source-attributed tiers)
CREATE TABLE IF NOT EXISTS manacommunity.biomarker_reference_range (
    id               BIGSERIAL PRIMARY KEY,
    biomarker_code   VARCHAR(64)   NOT NULL REFERENCES manacommunity.biomarker_definition(code) ON DELETE CASCADE,
    range_tier       VARCHAR(32)   NOT NULL DEFAULT 'CLINICAL_TARGET',
    sex              VARCHAR(16)   NOT NULL DEFAULT 'ALL',
    age_min          INT,
    age_max          INT,
    low_value        NUMERIC(12,4),
    high_value       NUMERIC(12,4),
    unit             VARCHAR(32)   NOT NULL,
    source_name      VARCHAR(200)  NOT NULL,
    clinical_context VARCHAR(500),
    created_at       TIMESTAMP     NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_biomarker_range_code ON manacommunity.biomarker_reference_range(biomarker_code, range_tier);

-- 3. Uploaded Lab Report Extractions & User Verification Workflow
CREATE TABLE IF NOT EXISTS manacommunity.health_report_extraction (
    id                  BIGSERIAL PRIMARY KEY,
    extraction_uuid     UUID          NOT NULL UNIQUE,
    tenant_id           BIGINT        NOT NULL,
    resident_user_id    BIGINT        NOT NULL,
    patient_id          UUID          NOT NULL,
    medical_record_id   BIGINT,
    source_filename     VARCHAR(255),
    source_mime_type    VARCHAR(100),
    lab_name            VARCHAR(200),
    report_date         DATE,
    raw_text            TEXT,
    extracted_json      TEXT          NOT NULL,
    status              VARCHAR(32)   NOT NULL DEFAULT 'PENDING_VERIFICATION',
    verified_by_user_id BIGINT,
    verified_at         TIMESTAMP,
    created_at          TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMP     NOT NULL DEFAULT NOW(),
    created_by          BIGINT,
    updated_by          BIGINT
);

CREATE INDEX IF NOT EXISTS idx_report_extraction_patient ON manacommunity.health_report_extraction(tenant_id, patient_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_report_extraction_user    ON manacommunity.health_report_extraction(tenant_id, resident_user_id, status);

-- 4. Verified Longitudinal Biomarker Observations
CREATE TABLE IF NOT EXISTS manacommunity.health_biomarker_observation (
    id                   BIGSERIAL PRIMARY KEY,
    observation_uuid     UUID           NOT NULL UNIQUE,
    tenant_id            BIGINT         NOT NULL,
    resident_user_id     BIGINT         NOT NULL,
    patient_id           UUID           NOT NULL,
    medical_record_id    BIGINT,
    extraction_id        BIGINT         REFERENCES manacommunity.health_report_extraction(id) ON DELETE SET NULL,
    biomarker_code       VARCHAR(64)    NOT NULL,
    biomarker_name       VARCHAR(150)   NOT NULL,
    category             VARCHAR(40)    NOT NULL,
    numeric_value        NUMERIC(14,4)  NOT NULL,
    unit                 VARCHAR(32)    NOT NULL,
    lab_reference_low    NUMERIC(14,4),
    lab_reference_high   NUMERIC(14,4),
    lab_reference_text   VARCHAR(200),
    reference_source     VARCHAR(200),
    status_flag          VARCHAR(32)    NOT NULL DEFAULT 'UNSPECIFIED',
    lab_name             VARCHAR(200),
    observed_date        DATE           NOT NULL,
    verified_by_resident BOOLEAN        NOT NULL DEFAULT TRUE,
    notes                TEXT,
    created_at           TIMESTAMP      NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMP      NOT NULL DEFAULT NOW(),
    created_by           BIGINT,
    updated_by           BIGINT
);

CREATE INDEX IF NOT EXISTS idx_biomarker_obs_patient_code ON manacommunity.health_biomarker_observation(tenant_id, patient_id, biomarker_code, observed_date DESC);
CREATE INDEX IF NOT EXISTS idx_biomarker_obs_user_date    ON manacommunity.health_biomarker_observation(tenant_id, resident_user_id, observed_date DESC);

-- 5. Medications & Supplements Tracker
CREATE TABLE IF NOT EXISTS manacommunity.health_medication_supplement (
    id                BIGSERIAL PRIMARY KEY,
    item_uuid         UUID         NOT NULL UNIQUE,
    tenant_id         BIGINT       NOT NULL,
    resident_user_id  BIGINT       NOT NULL,
    patient_id        UUID         NOT NULL,
    item_type         VARCHAR(24)  NOT NULL DEFAULT 'MEDICATION',
    name              VARCHAR(200) NOT NULL,
    dosage            VARCHAR(120),
    frequency         VARCHAR(120),
    schedule_time     VARCHAR(80),
    start_date        DATE         NOT NULL,
    end_date          DATE,
    prescribed_by     VARCHAR(150),
    linked_record_id  BIGINT,
    reminder_enabled  BOOLEAN      NOT NULL DEFAULT TRUE,
    is_active         BOOLEAN      NOT NULL DEFAULT TRUE,
    notes             TEXT,
    created_at        TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMP    NOT NULL DEFAULT NOW(),
    created_by        BIGINT,
    updated_by        BIGINT
);

CREATE INDEX IF NOT EXISTS idx_med_supp_patient ON manacommunity.health_medication_supplement(tenant_id, patient_id, is_active);

-- 6. Granular Health Record Consent Grants (Who, What Scopes, Purpose, Expiry, Revocation)
CREATE TABLE IF NOT EXISTS manacommunity.health_record_consent_grant (
    id               BIGSERIAL PRIMARY KEY,
    grant_uuid       UUID         NOT NULL UNIQUE,
    tenant_id        BIGINT       NOT NULL,
    patient_id       UUID         NOT NULL,
    owner_user_id    BIGINT       NOT NULL,
    grantee_user_id  BIGINT,
    grantee_name     VARCHAR(200) NOT NULL,
    grantee_role     VARCHAR(40)  NOT NULL,
    allowed_scopes   VARCHAR(500) NOT NULL,
    purpose          VARCHAR(300) NOT NULL,
    valid_from       TIMESTAMP    NOT NULL DEFAULT NOW(),
    valid_until      TIMESTAMP,
    revoked          BOOLEAN      NOT NULL DEFAULT FALSE,
    revoked_at       TIMESTAMP,
    created_at       TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMP    NOT NULL DEFAULT NOW(),
    created_by       BIGINT,
    updated_by       BIGINT
);

CREATE INDEX IF NOT EXISTS idx_record_consent_owner   ON manacommunity.health_record_consent_grant(tenant_id, owner_user_id, revoked);
CREATE INDEX IF NOT EXISTS idx_record_consent_grantee ON manacommunity.health_record_consent_grant(tenant_id, grantee_user_id, revoked);

-- 7. AI Health Assistant Sessions & Messages (Grounded, Audited, Non-Diagnostic)
CREATE TABLE IF NOT EXISTS manacommunity.health_ai_session (
    id               BIGSERIAL PRIMARY KEY,
    session_uuid     UUID         NOT NULL UNIQUE,
    tenant_id        BIGINT       NOT NULL,
    resident_user_id BIGINT       NOT NULL,
    patient_id       UUID         NOT NULL,
    title            VARCHAR(200),
    ai_consent_acked BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at       TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_health_ai_session_user ON manacommunity.health_ai_session(tenant_id, resident_user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS manacommunity.health_ai_message (
    id                 BIGSERIAL PRIMARY KEY,
    session_id         BIGINT      NOT NULL REFERENCES manacommunity.health_ai_session(id) ON DELETE CASCADE,
    role               VARCHAR(20) NOT NULL,
    content            TEXT        NOT NULL,
    sources_json       TEXT,
    missing_data_notes TEXT,
    safety_notice      TEXT,
    created_at         TIMESTAMP   NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_health_ai_msg_session ON manacommunity.health_ai_message(session_id, created_at ASC);

-- Seed canonical clinical biomarker catalog (reference metadata only, never member data)
INSERT INTO manacommunity.biomarker_definition
    (code, name, aliases, category, default_unit, fhir_loinc_code, educational_summary, is_active)
SELECT b.code, b.name, b.aliases, b.category, b.default_unit, b.loinc, b.summary, TRUE
FROM (VALUES
    ('HBA1C',           'HbA1c (Glycated Hemoglobin)',  'hba1c,glycated hemoglobin,a1c',                    'METABOLIC',         '%',      '4548-4',  'Reflects average blood glucose levels over the previous 2 to 3 months.'),
    ('FASTING_GLUCOSE', 'Fasting Blood Glucose',        'fasting glucose,fbs,fasting blood sugar,glucose',   'METABOLIC',         'mg/dL',  '1558-6',  'Measures blood glucose after at least 8 hours of fasting.'),
    ('VITAMIN_D',       '25-Hydroxy Vitamin D',         'vitamin d,25-oh vitamin d,vit d,25(oh)d',           'VITAMINS_MINERALS', 'ng/mL',  '1989-3',  'Indicates body vitamin D stores supporting bone, calcium, and immune health.'),
    ('VITAMIN_B12',     'Vitamin B12',                  'vitamin b12,vit b12,cobalamin',                     'VITAMINS_MINERALS', 'pg/mL',  '2132-9',  'Essential vitamin involved in nerve function and red blood cell formation.'),
    ('FERRITIN',        'Serum Ferritin',               'ferritin',                                          'VITAMINS_MINERALS', 'ng/mL',  '2276-4',  'Protein that stores iron in cells and reflects overall iron reserves.'),
    ('TSH',             'Thyroid Stimulating Hormone',  'tsh,thyrotropin',                                   'THYROID',           'uIU/mL', '3016-3',  'Pituitary hormone that regulates thyroid hormone production.'),
    ('FREE_T4',         'Free Thyroxine (FT4)',         'free t4,ft4,thyroxine free',                        'THYROID',           'ng/dL',  '3024-7',  'Unbound circulating thyroxine available to tissues.'),
    ('HEMOGLOBIN',      'Hemoglobin',                   'hemoglobin,hb,haemoglobin',                         'BLOOD',             'g/dL',   '718-7',   'Oxygen-carrying protein in red blood cells.'),
    ('WBC',             'Total White Blood Cell Count', 'wbc,total leukocyte count,tlc,white blood cells',   'BLOOD',             '10^3/uL','6690-2',  'Immune cells circulating in blood that respond to infection and inflammation.'),
    ('PLATELETS',       'Platelet Count',               'platelets,plt,thrombocytes',                        'BLOOD',             '10^3/uL','777-3',   'Cell fragments essential for normal blood clotting.'),
    ('TOTAL_CHOLESTEROL','Total Cholesterol',           'total cholesterol,cholesterol total',               'LIPID',             'mg/dL',  '2093-3',  'Combined measure of cholesterol across blood lipoproteins.'),
    ('LDL',             'LDL Cholesterol',              'ldl,ldl cholesterol,ldl-c',                         'LIPID',             'mg/dL',  '13457-7', 'Low-density lipoprotein cholesterol measured in lipid panels.'),
    ('HDL',             'HDL Cholesterol',              'hdl,hdl cholesterol,hdl-c',                         'LIPID',             'mg/dL',  '2085-9',  'High-density lipoprotein cholesterol measured in lipid panels.'),
    ('TRIGLYCERIDES',   'Triglycerides',                'triglycerides,tg',                                  'LIPID',             'mg/dL',  '2571-8',  'Blood fats stored from unused calories and evaluated alongside cholesterol.'),
    ('ALT',             'ALT (SGPT)',                   'alt,sgpt,alanine aminotransferase',                 'LIVER',             'U/L',    '1742-6',  'Enzyme found primarily in liver cells.'),
    ('AST',             'AST (SGOT)',                   'ast,sgot,aspartate aminotransferase',               'LIVER',             'U/L',    '1920-8',  'Enzyme present in liver, heart, and muscle tissue.'),
    ('CREATININE',      'Serum Creatinine',             'creatinine,serum creatinine',                       'KIDNEY',            'mg/dL',  '2160-0',  'Waste product filtered by the kidneys used to evaluate kidney filtration.'),
    ('CRP',             'C-Reactive Protein (CRP)',     'crp,hs-crp,c-reactive protein',                     'INFLAMMATION',      'mg/L',   '1988-5',  'General marker that rises in response to inflammation in the body.')
) AS b(code, name, aliases, category, default_unit, loinc, summary)
WHERE NOT EXISTS (SELECT 1 FROM manacommunity.biomarker_definition d WHERE d.code = b.code);

INSERT INTO manacommunity.biomarker_reference_range
    (biomarker_code, range_tier, sex, low_value, high_value, unit, source_name, clinical_context)
SELECT r.code, r.tier, r.sex, r.low_val, r.high_val, r.unit, r.src, r.ctx
FROM (VALUES
    ('HBA1C',            'CLINICAL_TARGET', 'ALL',    4.0,   5.6,   '%',      'ADA Standards of Care (Adult Non-Diabetic Reference)', 'Lab report intervals may vary by assay method.'),
    ('FASTING_GLUCOSE',  'CLINICAL_TARGET', 'ALL',   70.0,  99.0,   'mg/dL',  'ADA Fasting Plasma Glucose Reference',               'Measured after >= 8 hours fasting.'),
    ('VITAMIN_D',        'CLINICAL_TARGET', 'ALL',   30.0, 100.0,   'ng/mL',  'Endocrine Society Reference Interval',               '20-29 ng/mL often flagged insufficient depending on lab.'),
    ('VITAMIN_B12',      'CLINICAL_TARGET', 'ALL',  200.0, 900.0,   'pg/mL',  'Standard Adult Serum B12 Reference',                 'Lab-specific assay intervals take precedence.'),
    ('FERRITIN',         'CLINICAL_TARGET', 'ALL',   20.0, 250.0,   'ng/mL',  'Standard Adult Ferritin Reference',                  'Reference range differs by biological sex and age.'),
    ('TSH',              'CLINICAL_TARGET', 'ALL',    0.4,   4.5,   'uIU/mL', 'American Thyroid Association Adult Reference',       'Third-generation assay adult interval.'),
    ('FREE_T4',          'CLINICAL_TARGET', 'ALL',    0.8,   1.8,   'ng/dL',  'Standard Adult Free T4 Reference',                   'Evaluated alongside TSH.'),
    ('HEMOGLOBIN',       'CLINICAL_TARGET', 'MALE',  13.5,  17.5,   'g/dL',   'WHO / Standard Adult Male Hemoglobin Reference',     'Adult male interval.'),
    ('HEMOGLOBIN',       'CLINICAL_TARGET', 'FEMALE',12.0,  15.5,   'g/dL',   'WHO / Standard Adult Female Hemoglobin Reference',   'Adult non-pregnant female interval.'),
    ('HEMOGLOBIN',       'CLINICAL_TARGET', 'ALL',   12.0,  17.5,   'g/dL',   'WHO Adult Hemoglobin Broad Reference',               'Use sex-specific lab interval where provided.'),
    ('WBC',              'CLINICAL_TARGET', 'ALL',    4.0,  11.0,   '10^3/uL','Standard Adult CBC Reference',                       'Total leukocyte count.'),
    ('PLATELETS',        'CLINICAL_TARGET', 'ALL',  150.0, 450.0,   '10^3/uL','Standard Adult CBC Reference',                       'Platelet count.'),
    ('TOTAL_CHOLESTEROL','CLINICAL_TARGET', 'ALL',    0.0, 199.0,   'mg/dL',  'NCEP ATP III Desirable Reference',                   'Interpreted with LDL, HDL, and clinical risk.'),
    ('LDL',              'CLINICAL_TARGET', 'ALL',    0.0,  99.0,   'mg/dL',  'NCEP ATP III Optimal LDL Reference',                 'Individual targets depend on cardiovascular risk.'),
    ('HDL',              'CLINICAL_TARGET', 'ALL',   40.0, 100.0,   'mg/dL',  'NCEP ATP III HDL Reference',                         'Higher HDL generally associated with lower risk.'),
    ('TRIGLYCERIDES',    'CLINICAL_TARGET', 'ALL',    0.0, 149.0,   'mg/dL',  'NCEP ATP III Normal Fasting Triglycerides',          'Fasting sample required.'),
    ('ALT',              'CLINICAL_TARGET', 'ALL',    7.0,  56.0,   'U/L',    'Standard Adult Liver Panel Reference',               'Lab upper limits vary slightly by analyzer.'),
    ('AST',              'CLINICAL_TARGET', 'ALL',   10.0,  40.0,   'U/L',    'Standard Adult Liver Panel Reference',               'Evaluated alongside ALT.'),
    ('CREATININE',       'CLINICAL_TARGET', 'ALL',    0.6,   1.3,   'mg/dL',  'Standard Adult Renal Panel Reference',               'Age, sex, and muscle mass affect creatinine.'),
    ('CRP',              'CLINICAL_TARGET', 'ALL',    0.0,   3.0,   'mg/L',   'AHA/CDC Standard CRP Reference',                     'Acute infection can temporarily elevate CRP.')
) AS r(code, tier, sex, low_val, high_val, unit, src, ctx)
WHERE NOT EXISTS (
    SELECT 1 FROM manacommunity.biomarker_reference_range existing
    WHERE existing.biomarker_code = r.code AND existing.range_tier = r.tier AND existing.sex = r.sex
);
