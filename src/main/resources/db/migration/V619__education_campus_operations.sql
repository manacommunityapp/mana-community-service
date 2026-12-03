CREATE TABLE IF NOT EXISTS manacommunity.education_library_books (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL,
 isbn VARCHAR(32), title VARCHAR(240) NOT NULL, author VARCHAR(200), category VARCHAR(100),
 copies_total INTEGER NOT NULL DEFAULT 1 CHECK(copies_total>0), copies_available INTEGER NOT NULL DEFAULT 1 CHECK(copies_available>=0 AND copies_available<=copies_total),
 active BOOLEAN NOT NULL DEFAULT TRUE, created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(institution_id,community_id) REFERENCES manacommunity.education_institutions(id,community_id)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_library_loans (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, book_id BIGINT NOT NULL REFERENCES manacommunity.education_library_books(id),
 student_id BIGINT NOT NULL, issued_on DATE NOT NULL DEFAULT CURRENT_DATE, due_on DATE NOT NULL, returned_on DATE, status VARCHAR(16) NOT NULL DEFAULT 'ISSUED' CHECK(status IN ('ISSUED','RETURNED','LOST')),
 issued_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), returned_by BIGINT REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(student_id,institution_id,community_id) REFERENCES manacommunity.education_students(id,institution_id,community_id)
);
CREATE INDEX IF NOT EXISTS idx_education_library_open_loans ON manacommunity.education_library_loans(institution_id,community_id,student_id,status);
CREATE TABLE IF NOT EXISTS manacommunity.education_hostel_rooms (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, branch_id BIGINT NOT NULL, building VARCHAR(100) NOT NULL,
 room_number VARCHAR(30) NOT NULL, capacity INTEGER NOT NULL CHECK(capacity>0), active BOOLEAN NOT NULL DEFAULT TRUE, created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(branch_id,institution_id,community_id) REFERENCES manacommunity.education_branches(id,institution_id,community_id), UNIQUE(institution_id,branch_id,room_number)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_hostel_allocations (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, room_id BIGINT NOT NULL REFERENCES manacommunity.education_hostel_rooms(id),
 student_id BIGINT NOT NULL, start_date DATE NOT NULL DEFAULT CURRENT_DATE, end_date DATE, status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','ENDED')),
 allocated_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(student_id,institution_id,community_id) REFERENCES manacommunity.education_students(id,institution_id,community_id)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_education_hostel_active_student ON manacommunity.education_hostel_allocations(student_id) WHERE status='ACTIVE';
CREATE TABLE IF NOT EXISTS manacommunity.education_transport_routes (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, branch_id BIGINT NOT NULL, code VARCHAR(40) NOT NULL, name VARCHAR(120) NOT NULL,
 stops JSONB NOT NULL DEFAULT '[]'::jsonb, active BOOLEAN NOT NULL DEFAULT TRUE, created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(branch_id,institution_id,community_id) REFERENCES manacommunity.education_branches(id,institution_id,community_id), UNIQUE(institution_id,code)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_transport_vehicles (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, route_id BIGINT NOT NULL REFERENCES manacommunity.education_transport_routes(id),
 registration_number VARCHAR(24) NOT NULL, capacity INTEGER NOT NULL CHECK(capacity>0), driver_name VARCHAR(120), driver_phone VARCHAR(30), active BOOLEAN NOT NULL DEFAULT TRUE,
 created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), UNIQUE(institution_id,registration_number)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_transport_assignments (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, route_id BIGINT NOT NULL REFERENCES manacommunity.education_transport_routes(id),
 student_id BIGINT NOT NULL, stop_name VARCHAR(160), start_date DATE NOT NULL DEFAULT CURRENT_DATE, end_date DATE, status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','ENDED')),
 assigned_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(student_id,institution_id,community_id) REFERENCES manacommunity.education_students(id,institution_id,community_id)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_education_transport_active_assignment ON manacommunity.education_transport_assignments(student_id) WHERE status='ACTIVE';
CREATE TABLE IF NOT EXISTS manacommunity.education_transport_locations (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, vehicle_id BIGINT NOT NULL REFERENCES manacommunity.education_transport_vehicles(id),
 latitude NUMERIC(10,7) NOT NULL CHECK(latitude BETWEEN -90 AND 90), longitude NUMERIC(10,7) NOT NULL CHECK(longitude BETWEEN -180 AND 180), accuracy_meters NUMERIC(8,2), speed_kph NUMERIC(7,2), recorded_at TIMESTAMPTZ NOT NULL, received_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_education_transport_location_latest ON manacommunity.education_transport_locations(vehicle_id,recorded_at DESC);
CREATE TABLE IF NOT EXISTS manacommunity.education_campus_visitors (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, visitor_name VARCHAR(160) NOT NULL, phone VARCHAR(30), purpose VARCHAR(240) NOT NULL,
 host_user_id BIGINT REFERENCES manacommunity.app_user(id), student_id BIGINT, expected_at TIMESTAMPTZ, checked_in_at TIMESTAMPTZ, checked_out_at TIMESTAMPTZ,
 status VARCHAR(16) NOT NULL DEFAULT 'EXPECTED' CHECK(status IN ('EXPECTED','CHECKED_IN','CHECKED_OUT','CANCELLED')), created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(student_id,institution_id,community_id) REFERENCES manacommunity.education_students(id,institution_id,community_id)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_campus_inventory (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, branch_id BIGINT NOT NULL, sku VARCHAR(60) NOT NULL, name VARCHAR(180) NOT NULL,
 category VARCHAR(100), unit VARCHAR(24) NOT NULL DEFAULT 'UNIT', quantity NUMERIC(14,3) NOT NULL DEFAULT 0 CHECK(quantity>=0), reorder_level NUMERIC(14,3) NOT NULL DEFAULT 0 CHECK(reorder_level>=0), active BOOLEAN NOT NULL DEFAULT TRUE,
 created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), FOREIGN KEY(branch_id,institution_id,community_id) REFERENCES manacommunity.education_branches(id,institution_id,community_id), UNIQUE(institution_id,branch_id,sku)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_inventory_movements (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, item_id BIGINT NOT NULL REFERENCES manacommunity.education_campus_inventory(id), movement_type VARCHAR(16) NOT NULL CHECK(movement_type IN ('RECEIPT','ISSUE','ADJUSTMENT')),
 quantity NUMERIC(14,3) NOT NULL CHECK(quantity>0), reference VARCHAR(120), notes VARCHAR(500), recorded_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE TABLE IF NOT EXISTS manacommunity.education_canteen_items (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, name VARCHAR(160) NOT NULL, description VARCHAR(300), price NUMERIC(12,2) NOT NULL CHECK(price>=0), available BOOLEAN NOT NULL DEFAULT TRUE,
 created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), FOREIGN KEY(institution_id,community_id) REFERENCES manacommunity.education_institutions(id,community_id)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_canteen_orders (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, student_id BIGINT NOT NULL, total NUMERIC(12,2) NOT NULL CHECK(total>=0), status VARCHAR(16) NOT NULL DEFAULT 'PLACED' CHECK(status IN ('PLACED','ACCEPTED','READY','FULFILLED','CANCELLED')),
 ordered_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), FOREIGN KEY(student_id,institution_id,community_id) REFERENCES manacommunity.education_students(id,institution_id,community_id)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_canteen_order_lines (
 id BIGSERIAL PRIMARY KEY, order_id BIGINT NOT NULL REFERENCES manacommunity.education_canteen_orders(id) ON DELETE CASCADE, item_id BIGINT NOT NULL REFERENCES manacommunity.education_canteen_items(id), item_name VARCHAR(160) NOT NULL, unit_price NUMERIC(12,2) NOT NULL, quantity INTEGER NOT NULL CHECK(quantity>0), line_total NUMERIC(12,2) NOT NULL
);
CREATE TABLE IF NOT EXISTS manacommunity.education_campus_devices (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, branch_id BIGINT NOT NULL, device_code VARCHAR(80) NOT NULL,
 integration_type VARCHAR(16) NOT NULL CHECK(integration_type IN ('BIOMETRIC','RFID')), secret_hash CHAR(64) NOT NULL, active BOOLEAN NOT NULL DEFAULT TRUE,
 created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), FOREIGN KEY(branch_id,institution_id,community_id) REFERENCES manacommunity.education_branches(id,institution_id,community_id), UNIQUE(institution_id,device_code)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_device_attendance_events (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, device_id BIGINT NOT NULL REFERENCES manacommunity.education_campus_devices(id), student_id BIGINT NOT NULL,
 event_reference VARCHAR(120) NOT NULL, method VARCHAR(16) NOT NULL CHECK(method IN ('BIOMETRIC','RFID')), event_type VARCHAR(10) NOT NULL CHECK(event_type IN ('IN','OUT')), occurred_at TIMESTAMPTZ NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(student_id,institution_id,community_id) REFERENCES manacommunity.education_students(id,institution_id,community_id), UNIQUE(device_id,event_reference)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_student_device_credentials (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, student_id BIGINT NOT NULL,
 credential_hash CHAR(64) NOT NULL, method VARCHAR(16) NOT NULL CHECK(method IN ('BIOMETRIC','RFID')), active BOOLEAN NOT NULL DEFAULT TRUE,
 created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
 FOREIGN KEY(student_id,institution_id,community_id) REFERENCES manacommunity.education_students(id,institution_id,community_id), UNIQUE(institution_id,credential_hash)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_staff_compensation (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id), monthly_salary NUMERIC(14,2) NOT NULL CHECK(monthly_salary>=0), currency VARCHAR(8) NOT NULL DEFAULT 'INR', effective_from DATE NOT NULL, effective_to DATE, active BOOLEAN NOT NULL DEFAULT TRUE,
 created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), FOREIGN KEY(institution_id,community_id) REFERENCES manacommunity.education_institutions(id,community_id), UNIQUE(institution_id,user_id,effective_from)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_payroll_runs (
 id BIGSERIAL PRIMARY KEY, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, period_month DATE NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' CHECK(status IN ('DRAFT','APPROVED','PAID')),
 total_amount NUMERIC(14,2) NOT NULL DEFAULT 0, created_by BIGINT NOT NULL REFERENCES manacommunity.app_user(id), approved_by BIGINT REFERENCES manacommunity.app_user(id), paid_by BIGINT REFERENCES manacommunity.app_user(id), created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(), UNIQUE(institution_id,period_month)
);
CREATE TABLE IF NOT EXISTS manacommunity.education_payroll_lines (
 id BIGSERIAL PRIMARY KEY, payroll_run_id BIGINT NOT NULL REFERENCES manacommunity.education_payroll_runs(id) ON DELETE CASCADE, institution_id BIGINT NOT NULL, community_id BIGINT NOT NULL, user_id BIGINT NOT NULL REFERENCES manacommunity.app_user(id), gross_amount NUMERIC(14,2) NOT NULL CHECK(gross_amount>=0), deduction_amount NUMERIC(14,2) NOT NULL DEFAULT 0 CHECK(deduction_amount>=0), net_amount NUMERIC(14,2) NOT NULL CHECK(net_amount>=0), status VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK(status IN ('PENDING','PAID')),
 UNIQUE(payroll_run_id,user_id)
);
