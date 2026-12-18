-- Education P1 gaps (Vikku parity): library reservations + fines, hostel roll call + mess menu,
-- transport vehicle maintenance + fuel logs.

-- ---------------------------------------------------------------- Library
CREATE TABLE IF NOT EXISTS manacommunity.education_library_settings (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    fine_per_day NUMERIC(8,2) NOT NULL DEFAULT 1 CHECK (fine_per_day >= 0),
    grace_days INTEGER NOT NULL DEFAULT 0 CHECK (grace_days >= 0),
    max_fine_per_loan NUMERIC(10,2) CHECK (max_fine_per_loan IS NULL OR max_fine_per_loan >= 0),
    reservation_hold_days INTEGER NOT NULL DEFAULT 3 CHECK (reservation_hold_days > 0),
    updated_by BIGINT REFERENCES manacommunity.app_user(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_lib_settings_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE,
    CONSTRAINT uq_edu_lib_settings_inst UNIQUE (institution_id)
);

CREATE TABLE IF NOT EXISTS manacommunity.education_library_reservations (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    book_id BIGINT NOT NULL REFERENCES manacommunity.education_library_books(id),
    student_id BIGINT NOT NULL,
    status VARCHAR(12) NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED','READY','FULFILLED','CANCELLED','EXPIRED')),
    queued_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ready_at TIMESTAMPTZ,
    hold_until DATE,
    fulfilled_loan_id BIGINT REFERENCES manacommunity.education_library_loans(id),
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    CONSTRAINT fk_edu_lib_res_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_edu_lib_res_active
    ON manacommunity.education_library_reservations (book_id, student_id) WHERE status IN ('QUEUED','READY');
CREATE INDEX IF NOT EXISTS idx_edu_lib_res_queue
    ON manacommunity.education_library_reservations (book_id, status, queued_at);

CREATE TABLE IF NOT EXISTS manacommunity.education_library_fines (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    loan_id BIGINT NOT NULL REFERENCES manacommunity.education_library_loans(id),
    student_id BIGINT NOT NULL,
    days_overdue INTEGER NOT NULL CHECK (days_overdue > 0),
    amount NUMERIC(10,2) NOT NULL CHECK (amount >= 0),
    status VARCHAR(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','PAID','WAIVED')),
    settled_at TIMESTAMPTZ,
    settled_by BIGINT REFERENCES manacommunity.app_user(id),
    note VARCHAR(300),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_lib_fine_loan UNIQUE (loan_id),
    CONSTRAINT fk_edu_lib_fine_student FOREIGN KEY (student_id, institution_id, community_id)
        REFERENCES manacommunity.education_students(id, institution_id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_lib_fine_student ON manacommunity.education_library_fines (institution_id, community_id, student_id, status);

-- ---------------------------------------------------------------- Hostel
CREATE TABLE IF NOT EXISTS manacommunity.education_hostel_roll_calls (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    allocation_id BIGINT NOT NULL REFERENCES manacommunity.education_hostel_allocations(id) ON DELETE CASCADE,
    student_id BIGINT NOT NULL,
    call_date DATE NOT NULL,
    session VARCHAR(10) NOT NULL CHECK (session IN ('MORNING','EVENING','NIGHT')),
    status VARCHAR(10) NOT NULL CHECK (status IN ('PRESENT','ABSENT','ON_LEAVE')),
    note VARCHAR(300),
    marked_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    marked_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_hostel_roll UNIQUE (allocation_id, call_date, session),
    CONSTRAINT fk_edu_hostel_roll_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_hostel_roll_day ON manacommunity.education_hostel_roll_calls (institution_id, community_id, call_date, session);

CREATE TABLE IF NOT EXISTS manacommunity.education_hostel_mess_menu (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    menu_date DATE NOT NULL,
    meal VARCHAR(10) NOT NULL CHECK (meal IN ('BREAKFAST','LUNCH','SNACKS','DINNER')),
    items VARCHAR(500) NOT NULL,
    created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_edu_mess_menu UNIQUE (institution_id, menu_date, meal),
    CONSTRAINT fk_edu_mess_menu_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);

-- ---------------------------------------------------------------- Transport
CREATE TABLE IF NOT EXISTS manacommunity.education_transport_maintenance (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    vehicle_id BIGINT NOT NULL REFERENCES manacommunity.education_transport_vehicles(id) ON DELETE CASCADE,
    service_date DATE NOT NULL,
    kind VARCHAR(12) NOT NULL CHECK (kind IN ('SERVICE','REPAIR','INSPECTION','INSURANCE','FITNESS','TYRES','OTHER')),
    description VARCHAR(500),
    cost NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (cost >= 0),
    odometer_km INTEGER CHECK (odometer_km IS NULL OR odometer_km >= 0),
    vendor_name VARCHAR(160),
    next_due_date DATE,
    recorded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_tr_maint_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_tr_maint_vehicle ON manacommunity.education_transport_maintenance (institution_id, community_id, vehicle_id, service_date DESC);
CREATE INDEX IF NOT EXISTS idx_edu_tr_maint_due ON manacommunity.education_transport_maintenance (institution_id, community_id, next_due_date) WHERE next_due_date IS NOT NULL;

CREATE TABLE IF NOT EXISTS manacommunity.education_transport_fuel_logs (
    id BIGSERIAL PRIMARY KEY,
    institution_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    vehicle_id BIGINT NOT NULL REFERENCES manacommunity.education_transport_vehicles(id) ON DELETE CASCADE,
    fill_date DATE NOT NULL,
    liters NUMERIC(8,2) NOT NULL CHECK (liters > 0),
    amount NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (amount >= 0),
    odometer_km INTEGER CHECK (odometer_km IS NULL OR odometer_km >= 0),
    station VARCHAR(160),
    recorded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_edu_tr_fuel_inst FOREIGN KEY (institution_id, community_id)
        REFERENCES manacommunity.education_institutions(id, community_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS idx_edu_tr_fuel_vehicle ON manacommunity.education_transport_fuel_logs (institution_id, community_id, vehicle_id, fill_date DESC);

DO $$
DECLARE tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'education_library_settings', 'education_library_reservations', 'education_library_fines',
        'education_hostel_roll_calls', 'education_hostel_mess_menu',
        'education_transport_maintenance', 'education_transport_fuel_logs'
    ] LOOP
        EXECUTE format('ALTER TABLE manacommunity.%I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE manacommunity.%I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_community_isolation_policy ON manacommunity.%I', tbl);
        EXECUTE format(
            'CREATE POLICY tenant_community_isolation_policy ON manacommunity.%I '
            || 'USING (community_id = manacommunity.current_tenant_community_id()) '
            || 'WITH CHECK (community_id = manacommunity.current_tenant_community_id())',
            tbl);
    END LOOP;
END $$;
