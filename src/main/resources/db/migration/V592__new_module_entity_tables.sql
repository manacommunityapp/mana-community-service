-- V592: Auto-generated CREATE TABLE IF NOT EXISTS for new entity modules
-- Generated from feat(backend-parity) entities with no prior migrations

CREATE TABLE IF NOT EXISTS properties (
    id BIGSERIAL PRIMARY KEY,
    community_id UUID NOT NULL,
    tower_id UUID,
    floor_id UUID,
    property_code VARCHAR(255) NOT NULL,
    property_name VARCHAR(255),
    property_type_code VARCHAR(255) NOT NULL,
    unit_number VARCHAR(255) NOT NULL,
    floor_number INTEGER,
    wing VARCHAR(255),
    facing VARCHAR(255),
    latitude NUMERIC(10,8),
    longitude NUMERIC(11,8),
    carpet_area NUMERIC(10,2),
    built_up_area NUMERIC(10,2),
    super_built_up_area NUMERIC(10,2),
    bedrooms INTEGER,
    bathrooms INTEGER,
    balconies INTEGER,
    furnished_status VARCHAR(255),
    covered_parking INTEGER,
    open_parking INTEGER,
    construction_status VARCHAR(255),
    occupancy_status VARCHAR(255),
    property_status VARCHAR(255),
    khata_number VARCHAR(255),
    registration_number VARCHAR(255),
    rera_unit_number VARCHAR(255),
    construction_year INTEGER,
    possession_date DATE,
    primary_image_url VARCHAR(255),
    last_purchase_price NUMERIC(15,2),
    current_market_value NUMERIC(15,2),
    monthly_maintenance NUMERIC(10,2)
);

CREATE TABLE IF NOT EXISTS biometric_access_logs (
    id BIGSERIAL PRIMARY KEY,
    turnstile_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    user_id BIGINT,
    person_type VARCHAR(50) NOT NULL,
    person_name VARCHAR(100) NOT NULL,
    unit_number VARCHAR(50),
    confidence_score NUMERIC(6,4) NOT NULL,
    access_decision VARCHAR(50) NOT NULL,
    failure_reason TEXT,
    snapshot_url VARCHAR(255),
    timestamp TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS biometric_turnstiles (
    id BIGSERIAL PRIMARY KEY,
    turnstile_identifier VARCHAR(100) NOT NULL,
    turnstile_name VARCHAR(150) NOT NULL,
    community_id BIGINT NOT NULL,
    gate_location VARCHAR(150) NOT NULL,
    direction VARCHAR(30) NOT NULL,
    ip_address VARCHAR(50),
    rtsp_stream_url VARCHAR(255),
    relay_unlock_ms INTEGER NOT NULL,
    status VARCHAR(50) NOT NULL,
    last_heartbeat TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS biometric_user_enrollments (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    person_type VARCHAR(50) NOT NULL,
    person_name VARCHAR(100) NOT NULL,
    unit_number VARCHAR(50),
    face_embedding_hash VARCHAR(255) NOT NULL,
    face_feature_version VARCHAR(50) NOT NULL,
    enrollment_status VARCHAR(50) NOT NULL,
    time_window_start VARCHAR(10),
    time_window_end VARCHAR(10),
    allowed_days VARCHAR(50),
    expiration_date TIMESTAMP,
    sync_version BIGINT NOT NULL,
    embedding_vector_b64 TEXT,
    revoked_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS access_biometric_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    gate_id VARCHAR(255),
    gate_name VARCHAR(255),
    subject_name VARCHAR(255),
    subject_role VARCHAR(255),
    recognition_type VARCHAR(50),
    turnstile_sync_latency_ms INTEGER,
    multi_gate_sync BOOLEAN,
    gates_propagated INTEGER,
    total_gates INTEGER,
    propagation_delay_ms INTEGER,
    spoof_attempt BOOLEAN,
    spoof_method VARCHAR(255),
    spoof_rejected BOOLEAN,
    lighting_condition VARCHAR(50),
    confidence_score DOUBLE PRECISION,
    threshold_score DOUBLE PRECISION,
    access_granted BOOLEAN,
    blacklisted BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS access_smart_lock_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    lock_id VARCHAR(255),
    lock_model VARCHAR(255),
    flat_number VARCHAR(255),
    pin_type VARCHAR(50),
    generated_pin VARCHAR(255),
    valid_from VARCHAR(255),
    valid_until VARCHAR(255),
    clock_drift_tolerance_sec INTEGER,
    actual_clock_drift_sec INTEGER,
    internet_connected BOOLEAN,
    pin_accepted BOOLEAN,
    boundary_minute_test BOOLEAN,
    early_access_blocked BOOLEAN,
    expired_access_blocked BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS access_vehicle_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    vehicle_number VARCHAR(255),
    rfid_tag_id VARCHAR(255),
    gate_id VARCHAR(255),
    gate_name VARCHAR(255),
    basement_level VARCHAR(255),
    last_event VARCHAR(50),
    attempted_event VARCHAR(50),
    anti_passback_triggered BOOLEAN,
    entry_allowed BOOLEAN,
    visitor_parking_spots_total INTEGER,
    visitor_parking_spots_used INTEGER,
    capacity_limit_enforced BOOLEAN,
    overflow_redirected BOOLEAN,
    redirected_to VARCHAR(255),
    rfid_read_distance_cm INTEGER,
    rfid_read_time_ms INTEGER,
    boom_barrier_opened BOOLEAN,
    boom_barrier_response_ms INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS device_fragmentation_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    device_model VARCHAR(255),
    os_name VARCHAR(255),
    os_version VARCHAR(255),
    screen_size VARCHAR(255),
    ram_mb INTEGER,
    browser_engine VARCHAR(255),
    responsive_layout BOOLEAN,
    touch_target_size BOOLEAN,
    notch_safe_area BOOLEAN,
    low_end_performance BOOLEAN,
    load_time_sec DOUBLE PRECISION,
    target_load_time_sec DOUBLE PRECISION,
    crash_free BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS os_upgrade_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    platform VARCHAR(255),
    previous_version VARCHAR(255),
    upgraded_version VARCHAR(255),
    app_launch_success BOOLEAN,
    data_intact BOOLEAN,
    push_token_refreshed BOOLEAN,
    biometric_working BOOLEAN,
    deep_links_working BOOLEAN,
    background_sync_working BOOLEAN,
    permissions_retained BOOLEAN,
    deprecated_api_used VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS wcag_compliance_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    page_name VARCHAR(255),
    wcag_level VARCHAR(255),
    criterion_id VARCHAR(255),
    criterion_name VARCHAR(255),
    screen_reader_compatible BOOLEAN,
    keyboard_navigable BOOLEAN,
    contrast_ratio DOUBLE PRECISION,
    required_contrast DOUBLE PRECISION,
    alt_text_present BOOLEAN,
    aria_labels_correct BOOLEAN,
    focus_indicator_visible BOOLEAN,
    tool_used VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS accounting.audit_ledger_entries (
    entry_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    seq_no BIGINT NOT NULL,
    voucher_id UUID NOT NULL,
    voucher_number VARCHAR(100) NOT NULL,
    voucher_type VARCHAR(30) NOT NULL,
    posting_date DATE NOT NULL,
    source_system VARCHAR(20) NOT NULL,
    reverses_entry_id UUID,
    tax_snapshot_sha256 VARCHAR(64) NOT NULL,
    prev_entry_hash VARCHAR(64) NOT NULL,
    entry_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS accounting.tally_sync_conflicts (
    conflict_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    voucher_id UUID NOT NULL,
    tally_guid UUID NOT NULL,
    resolution_status VARCHAR(30) NOT NULL,
    resolved_by_user_id BIGINT,
    resolved_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS accounting.tally_sync_map (
    id BIGSERIAL PRIMARY KEY,
    society_id BIGINT NOT NULL,
    voucher_id UUID NOT NULL,
    tally_guid UUID NOT NULL,
    tally_voucher_number VARCHAR(100) NOT NULL,
    tally_alter_id BIGINT NOT NULL,
    cloud_entry_hash VARCHAR(64) NOT NULL,
    synced_payload_hash VARCHAR(64) NOT NULL,
    owner_source VARCHAR(20) NOT NULL,
    sync_status VARCHAR(30) NOT NULL,
    tally_xml TEXT,
    last_synced_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS accounting.tax_adjustment_notes (
    note_id UUID PRIMARY KEY,
    batch_id UUID NOT NULL,
    society_id BIGINT NOT NULL,
    original_voucher_id UUID NOT NULL,
    note_type VARCHAR(20) NOT NULL,
    note_number VARCHAR(100) NOT NULL,
    delta_paise BIGINT NOT NULL,
    rule_version_id UUID NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS accounting.tax_calculation_snapshots (
    snapshot_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    voucher_id UUID NOT NULL,
    voucher_number VARCHAR(100) NOT NULL,
    rule_version_id UUID NOT NULL,
    rule_family VARCHAR(30) NOT NULL,
    fy_code VARCHAR(10) NOT NULL,
    supply_date DATE NOT NULL,
    base_amount_paise BIGINT NOT NULL,
    computed_tax_paise BIGINT NOT NULL,
    cgst_paise BIGINT NOT NULL,
    sgst_paise BIGINT NOT NULL,
    tds_paise BIGINT NOT NULL,
    applied_rate_bps INTEGER NOT NULL,
    snapshot_sha256 VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS accounting.tax_recalculation_batches (
    batch_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    fy_code VARCHAR(10) NOT NULL,
    rule_family VARCHAR(30) NOT NULL,
    target_rule_version_id UUID NOT NULL,
    from_date DATE NOT NULL,
    to_date DATE NOT NULL,
    evaluated_count INTEGER NOT NULL,
    adjusted_count INTEGER NOT NULL,
    net_delta_paise BIGINT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS accounting.tax_rule_versions (
    rule_version_id UUID PRIMARY KEY,
    rule_family VARCHAR(30) NOT NULL,
    fy_code VARCHAR(10) NOT NULL,
    version_no INTEGER NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    published_at TIMESTAMP WITH TIME ZONE NOT NULL,
    gazette_ref VARCHAR(200),
    spec_sha256 VARCHAR(64) NOT NULL
);

CREATE TABLE IF NOT EXISTS accounting.vendor_fy_tds_ledger (
    id BIGSERIAL PRIMARY KEY,
    society_id BIGINT NOT NULL,
    fy_code VARCHAR(10) NOT NULL,
    vendor_pan VARCHAR(10) NOT NULL,
    tds_section VARCHAR(20) NOT NULL,
    cumulative_gross_paise BIGINT NOT NULL,
    cumulative_tds_paise BIGINT NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS accounting.vendor_pan_registry (
    pan VARCHAR(10) PRIMARY KEY,
    entity_type_char VARCHAR(1) NOT NULL,
    pan_status VARCHAR(30) NOT NULL,
    sec_206ab_specified BOOLEAN NOT NULL,
    lower_deduction_rate NUMERIC(5,2),
    lower_deduction_cap BIGINT,
    verified_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS adtech.ad_campaigns (
    id BIGSERIAL PRIMARY KEY,
    campaign_id UUID NOT NULL,
    tenant_id BIGINT NOT NULL,
    brand_id VARCHAR(100) NOT NULL,
    brand_name VARCHAR(255) NOT NULL,
    name VARCHAR(300) NOT NULL,
    total_budget_paise BIGINT NOT NULL,
    spent_paise BIGINT NOT NULL,
    cpm_paise BIGINT NOT NULL,
    daily_cap_paise BIGINT,
    freq_cap_per_day INTEGER NOT NULL,
    targeting jsonb NOT NULL,
    status VARCHAR(30) NOT NULL,
    start_at TIMESTAMP WITH TIME ZONE NOT NULL,
    end_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP NOT NULL,
    created_by BIGINT NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    updated_by BIGINT NOT NULL,
    deleted BOOLEAN NOT NULL,
    version INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS adtech.ad_clicks (
    id BIGSERIAL PRIMARY KEY,
    impression_id UUID NOT NULL,
    campaign_id UUID NOT NULL,
    clicked_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS adtech.ad_creatives (
    id BIGSERIAL PRIMARY KEY,
    creative_id UUID NOT NULL,
    campaign_id UUID NOT NULL,
    creative_type VARCHAR(30) NOT NULL,
    asset_url VARCHAR(1000) NOT NULL,
    cta_url VARCHAR(1000) NOT NULL,
    cta_text VARCHAR(100),
    headline VARCHAR(300),
    body_text TEXT,
    brand_logo_url VARCHAR(1000),
    weight INTEGER NOT NULL,
    width_px INTEGER,
    height_px INTEGER,
    created_at TIMESTAMP NOT NULL,
    deleted BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS adtech.ad_impressions (
    impression_id UUID PRIMARY KEY,
    campaign_id UUID NOT NULL,
    user_id VARCHAR(100) NOT NULL,
    society_id VARCHAR(100) NOT NULL,
    placement_id VARCHAR(100) NOT NULL,
    cost_paise BIGINT NOT NULL,
    fired_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS adtech.kiosk_devices (
    kiosk_id VARCHAR(100) PRIMARY KEY,
    society_id VARCHAR(100) NOT NULL,
    label VARCHAR(255),
    status VARCHAR(30) NOT NULL,
    last_sync_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS adtech.sample_vouchers (
    id VARCHAR(100) PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    campaign_id VARCHAR(100) NOT NULL,
    campaign_name VARCHAR(255) NOT NULL,
    brand_name VARCHAR(255) NOT NULL,
    brand_logo_url VARCHAR(1000),
    product_name VARCHAR(255) NOT NULL,
    product_image_url VARCHAR(1000),
    description TEXT,
    society_id VARCHAR(100) NOT NULL,
    kiosk_location VARCHAR(255),
    kiosk_open_from VARCHAR(50),
    kiosk_open_until VARCHAR(50),
    valid_from TIMESTAMP WITH TIME ZONE NOT NULL,
    valid_until TIMESTAMP WITH TIME ZONE NOT NULL,
    max_claims INTEGER,
    hmac_key_encrypted TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    deleted BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS adtech.voucher_claims (
    vid VARCHAR(100) PRIMARY KEY,
    voucher_id VARCHAR(100) NOT NULL,
    cid VARCHAR(100) NOT NULL,
    uid VARCHAR(100) NOT NULL,
    sid VARCHAR(100) NOT NULL,
    nonce VARCHAR(32) NOT NULL,
    hmac_suffix VARCHAR(128) NOT NULL,
    totp_secret_encrypted TEXT NOT NULL,
    status VARCHAR(30) NOT NULL,
    issued_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    redeemed_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS adtech.voucher_redemptions (
    vid VARCHAR(100) PRIMARY KEY,
    uid VARCHAR(100) NOT NULL,
    kiosk_id VARCHAR(100) NOT NULL,
    redeemed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    synced_at TIMESTAMP WITH TIME ZONE NOT NULL,
    is_conflicted BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS booking_waitlist (
    id BIGSERIAL PRIMARY KEY,
    slot_id BIGINT NOT NULL,
    facility_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    flat_no VARCHAR(20),
    position INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    offered_at TIMESTAMP WITH TIME ZONE,
    offer_expires_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS facilities (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    facility_code VARCHAR(40) NOT NULL,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    facility_type VARCHAR(40) NOT NULL,
    capacity INTEGER,
    slot_duration_minutes INTEGER NOT NULL,
    open_hour INTEGER NOT NULL,
    close_hour INTEGER NOT NULL,
    peak_start_hour INTEGER,
    peak_end_hour INTEGER,
    hourly_rate NUMERIC(10,2),
    max_bookings_per_flat_per_week INTEGER NOT NULL,
    max_concurrent_peak_bookings INTEGER NOT NULL,
    advance_booking_days INTEGER NOT NULL,
    cancellation_cutoff_hours INTEGER NOT NULL,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS facility_slots (
    id BIGSERIAL PRIMARY KEY,
    facility_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    slot_date DATE NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    status VARCHAR(20) NOT NULL,
    booked_by_resident_id BIGINT,
    booked_by_flat_no VARCHAR(20),
    booking_reference VARCHAR(40),
    is_peak_hour BOOLEAN NOT NULL,
    version BIGINT
);

CREATE TABLE IF NOT EXISTS flat_booking_quotas (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    flat_no VARCHAR(20) NOT NULL,
    facility_id BIGINT NOT NULL,
    week_start DATE NOT NULL,
    bookings_used INTEGER NOT NULL,
    active_peak_bookings INTEGER NOT NULL,
    version BIGINT
);

CREATE TABLE IF NOT EXISTS asset_inspections (
    id BIGSERIAL PRIMARY KEY,
    asset_id BIGINT,
    qr_code_scanned VARCHAR(255),
    technician_id VARCHAR(255),
    technician_name VARCHAR(255),
    inspection_type VARCHAR(50),
    result VARCHAR(50),
    readings_json VARCHAR(255),
    parts_replaced_json VARCHAR(255),
    photo_urls VARCHAR(255),
    remarks VARCHAR(255),
    pressure_reading DOUBLE PRECISION,
    temperature_reading DOUBLE PRECISION,
    voltage_reading DOUBLE PRECISION,
    run_hours INTEGER,
    tamper_detected BOOLEAN,
    qr_match_verified BOOLEAN,
    gps_lat DOUBLE PRECISION,
    gps_lng DOUBLE PRECISION,
    inspected_at TIMESTAMP,
    inspection_duration_sec BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS housekeeping_tasks (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    location_id VARCHAR(255),
    location_name VARCHAR(255),
    location_type VARCHAR(50),
    tower_name VARCHAR(255),
    floor VARCHAR(255),
    qr_code VARCHAR(255),
    status VARCHAR(50),
    priority VARCHAR(50),
    assigned_staff_id VARCHAR(255),
    assigned_staff_name VARCHAR(255),
    supervisor_id VARCHAR(255),
    scheduled_time TIME,
    started_at TIMESTAMP,
    completed_at TIMESTAMP,
    duration_minutes BIGINT,
    checklist_json VARCHAR(255),
    completed_items_json VARCHAR(255),
    photo_before_url VARCHAR(255),
    photo_after_url VARCHAR(255),
    resident_reported BOOLEAN,
    resident_report_qr_scan VARCHAR(255),
    resident_reported_at TIMESTAMP,
    resident_remarks VARCHAR(255),
    escalated BOOLEAN,
    escalation_reason VARCHAR(255),
    escalated_at TIMESTAMP,
    escalation_level INTEGER,
    rating_score DOUBLE PRECISION,
    rating_remarks VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS society_assets (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    qr_code VARCHAR(255),
    asset_tag VARCHAR(255),
    name VARCHAR(255),
    category VARCHAR(50),
    location VARCHAR(255),
    tower_name VARCHAR(255),
    floor VARCHAR(255),
    make VARCHAR(255),
    model_number VARCHAR(255),
    serial_number VARCHAR(255),
    purchase_date DATE,
    purchase_cost DOUBLE PRECISION,
    current_book_value DOUBLE PRECISION,
    depreciation_method VARCHAR(50),
    annual_depreciation_rate DOUBLE PRECISION,
    useful_life_years INTEGER,
    warranty_start_date DATE,
    warranty_end_date DATE,
    warranty_provider VARCHAR(255),
    warranty_claim_count INTEGER,
    status VARCHAR(50),
    last_inspection_date DATE,
    next_inspection_due DATE,
    inspection_interval_days INTEGER,
    total_inspections INTEGER,
    overdue_inspections INTEGER,
    compliance_status VARCHAR(50),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.revinfo (
    rev SERIAL PRIMARY KEY,
    revtstmp BIGINT,
    user_id BIGINT
);

CREATE TABLE IF NOT EXISTS approval_workflow (
    id BIGSERIAL PRIMARY KEY,
    resource_id BIGINT,
    category_id BIGINT,
    workflow_name VARCHAR(100) NOT NULL,
    step_order INTEGER NOT NULL,
    step_type VARCHAR(30) NOT NULL,
    step_name VARCHAR(100),
    is_required BOOLEAN,
    approver_role VARCHAR(50),
    timeout_hours INTEGER,
    community_id BIGINT NOT NULL,
    is_active BOOLEAN,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS booking_analytics (
    id BIGSERIAL PRIMARY KEY,
    resource_id BIGINT NOT NULL,
    analytics_date DATE NOT NULL,
    total_bookings INTEGER,
    confirmed_bookings INTEGER,
    cancelled_bookings INTEGER,
    no_shows INTEGER,
    revenue NUMERIC(12,2),
    occupancy_percentage NUMERIC(5,2),
    average_rating NUMERIC(3,2),
    peak_hour_start TIME,
    peak_hour_end TIME,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS booking_approval (
    id BIGSERIAL PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    workflow_step_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    approved_by BIGINT,
    approved_at TIMESTAMP,
    comments VARCHAR(1000),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS booking_equipment (
    id BIGSERIAL PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    resource_id BIGINT NOT NULL,
    quantity INTEGER,
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS booking_waitlist (
    id BIGSERIAL PRIMARY KEY,
    resource_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    requested_date DATE NOT NULL,
    requested_start_time TIME NOT NULL,
    requested_end_time TIME NOT NULL,
    status VARCHAR(20) NOT NULL,
    notified_at TIMESTAMP,
    expires_at TIMESTAMP,
    position INTEGER,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS business_rule (
    id BIGSERIAL PRIMARY KEY,
    resource_id BIGINT,
    category_id BIGINT,
    rule_type VARCHAR(30) NOT NULL,
    rule_key VARCHAR(100),
    rule_value VARCHAR(500),
    rule_operator VARCHAR(20),
    description VARCHAR(500),
    is_active BOOLEAN,
    priority INTEGER,
    valid_from DATE,
    valid_to DATE,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS coupon (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(50) NOT NULL,
    description VARCHAR(500),
    discount_type VARCHAR(20) NOT NULL,
    discount_value NUMERIC(12,2) NOT NULL,
    max_uses INTEGER,
    current_uses INTEGER,
    valid_from TIMESTAMP,
    valid_to TIMESTAMP,
    min_booking_amount NUMERIC(12,2),
    max_discount_amount NUMERIC(12,2),
    is_active BOOLEAN,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS pricing_rule (
    id BIGSERIAL PRIMARY KEY,
    resource_id BIGINT,
    category_id BIGINT,
    pricing_type VARCHAR(25) NOT NULL,
    amount NUMERIC(12,2),
    percentage NUMERIC(5,2),
    description VARCHAR(500),
    is_active BOOLEAN,
    valid_from DATE,
    valid_to DATE,
    day_of_week VARCHAR(50),
    start_time TIME,
    end_time TIME,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS resource (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(150) NOT NULL,
    category_id BIGINT,
    description VARCHAR(1000),
    capacity INTEGER,
    location VARCHAR(200),
    building VARCHAR(100),
    floor VARCHAR(50),
    latitude DOUBLE PRECISION,
    longitude DOUBLE PRECISION,
    open_time TIME,
    close_time TIME,
    booking_duration_minutes INTEGER,
    minimum_duration_minutes INTEGER,
    maximum_duration_minutes INTEGER,
    buffer_time_minutes INTEGER,
    cleaning_time_minutes INTEGER,
    advance_booking_days INTEGER,
    max_bookings_per_user INTEGER,
    max_active_bookings INTEGER,
    cancellation_hours INTEGER,
    auto_cancel BOOLEAN,
    approval_required BOOLEAN,
    deposit_required BOOLEAN,
    payment_required BOOLEAN,
    allow_waitlist BOOLEAN,
    allow_guest BOOLEAN,
    qr_check_in BOOLEAN,
    recurring_booking_allowed BOOLEAN,
    max_capacity INTEGER,
    booking_type VARCHAR(20),
    status VARCHAR(20) NOT NULL,
    community_id BIGINT NOT NULL,
    created_by BIGINT,
    deleted BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS resource_booking (
    id BIGSERIAL PRIMARY KEY,
    booking_number VARCHAR(30) NOT NULL,
    resource_id BIGINT NOT NULL,
    booked_by BIGINT NOT NULL,
    booking_date DATE NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    end_date DATE,
    purpose VARCHAR(500),
    number_of_guests INTEGER,
    status VARCHAR(20) NOT NULL,
    approval_status VARCHAR(20),
    approved_by BIGINT,
    approved_at TIMESTAMP,
    qr_code VARCHAR(500),
    checked_in_at TIMESTAMP,
    checked_out_at TIMESTAMP,
    cancellation_reason VARCHAR(500),
    cancelled_at TIMESTAMP,
    total_amount NUMERIC(12,2),
    deposit_amount NUMERIC(12,2),
    tax_amount NUMERIC(12,2),
    discount_amount NUMERIC(12,2),
    payment_status VARCHAR(25),
    payment_reference VARCHAR(100),
    is_recurring BOOLEAN,
    recurring_pattern VARCHAR(100),
    parent_booking_id BIGINT,
    rating INTEGER,
    rating_comment VARCHAR(1000),
    rated_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    invoice_id BIGINT,
    payment_note VARCHAR(500),
    payment_order_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS resource_category (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    icon VARCHAR(50),
    color VARCHAR(20),
    description VARCHAR(500),
    display_order INTEGER,
    status VARCHAR(20) NOT NULL,
    image_url VARCHAR(500),
    community_id BIGINT NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS resource_document (
    id BIGSERIAL PRIMARY KEY,
    resource_id BIGINT NOT NULL,
    document_url VARCHAR(500) NOT NULL,
    file_name VARCHAR(200),
    file_type VARCHAR(50),
    file_size BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS resource_holiday (
    id BIGSERIAL PRIMARY KEY,
    resource_id BIGINT NOT NULL,
    holiday_date DATE NOT NULL,
    reason VARCHAR(300),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS resource_image (
    id BIGSERIAL PRIMARY KEY,
    resource_id BIGINT NOT NULL,
    image_url VARCHAR(500) NOT NULL,
    display_order INTEGER,
    is_primary BOOLEAN,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS resource_maintenance (
    id BIGSERIAL PRIMARY KEY,
    resource_id BIGINT NOT NULL,
    start_date TIMESTAMP NOT NULL,
    end_date TIMESTAMP NOT NULL,
    reason VARCHAR(500),
    maintenance_type VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    cost NUMERIC(12,2),
    vendor_name VARCHAR(200),
    vendor_contact VARCHAR(100),
    notes VARCHAR(1000),
    images TEXT,
    is_recurring BOOLEAN,
    recurring_pattern VARCHAR(100),
    community_id BIGINT NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS resource_schedule (
    id BIGSERIAL PRIMARY KEY,
    resource_id BIGINT NOT NULL,
    day_of_week VARCHAR(15) NOT NULL,
    open_time TIME,
    close_time TIME,
    is_available BOOLEAN,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS corpus_fund_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    opening_balance DOUBLE PRECISION,
    corpus_fund_amount DOUBLE PRECISION,
    gst_input_credit DOUBLE PRECISION,
    escrow_disputed_amount DOUBLE PRECISION,
    balance_locked BOOLEAN,
    gst_carryover_correct BOOLEAN,
    escrow_tracked BOOLEAN,
    pending_vendor_bills INTEGER,
    pending_bill_amount DOUBLE PRECISION,
    handover_snapshot_generated BOOLEAN,
    handover_date VARCHAR(255),
    rwa_accepted BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS snag_list_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    flat_number VARCHAR(255),
    room_name VARCHAR(255),
    defect_type VARCHAR(255),
    severity VARCHAR(255),
    photo_annotated BOOLEAN,
    assigned_contractor VARCHAR(255),
    contractor_trade VARCHAR(255),
    sla_days INTEGER,
    actual_days INTEGER,
    sla_breached BOOLEAN,
    reinspection_done BOOLEAN,
    signed_off BOOLEAN,
    possession_blocked BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS cfbos_account (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    code VARCHAR(20) NOT NULL,
    name VARCHAR(150) NOT NULL,
    account_group_id BIGINT NOT NULL,
    parent_account_id BIGINT,
    account_type VARCHAR(20) NOT NULL,
    is_system_account BOOLEAN NOT NULL,
    is_bank_account BOOLEAN NOT NULL,
    is_active BOOLEAN NOT NULL,
    requires_cost_center BOOLEAN NOT NULL,
    opening_balance NUMERIC(18,2) NOT NULL,
    current_balance NUMERIC(18,2) NOT NULL,
    description VARCHAR(255),
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_account_group (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(10) NOT NULL,
    name VARCHAR(100) NOT NULL,
    account_type VARCHAR(20) NOT NULL,
    parent_group_id BIGINT,
    display_order INTEGER NOT NULL,
    is_system BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS cfbos_accounting_period (
    id BIGSERIAL PRIMARY KEY,
    fiscal_year_id BIGINT NOT NULL,
    name VARCHAR(50) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    period_number INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    closed_by BIGINT,
    closed_at TIMESTAMP,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_cost_center (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    code VARCHAR(20) NOT NULL,
    name VARCHAR(100) NOT NULL,
    parent_id BIGINT,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS cfbos_fiscal_year (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    name VARCHAR(20) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    is_current BOOLEAN NOT NULL,
    closed_by BIGINT,
    closed_at TIMESTAMP,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_journal_entry (
    id BIGSERIAL PRIMARY KEY,
    entry_number VARCHAR(30) NOT NULL,
    entry_date DATE NOT NULL,
    fiscal_year_id BIGINT NOT NULL,
    accounting_period_id BIGINT NOT NULL,
    entry_type VARCHAR(20) NOT NULL,
    source_module VARCHAR(30),
    source_document_type VARCHAR(50),
    source_document_id BIGINT,
    narration VARCHAR(255) NOT NULL,
    total_debit NUMERIC(18,2) NOT NULL,
    total_credit NUMERIC(18,2) NOT NULL,
    status VARCHAR(20) NOT NULL,
    posted_by BIGINT,
    posted_at TIMESTAMP,
    reversed_by BIGINT,
    reversed_at TIMESTAMP,
    reversal_of_id BIGINT,
    version INTEGER NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_journal_line (
    id BIGSERIAL PRIMARY KEY,
    journal_entry_id BIGINT NOT NULL,
    account_id BIGINT NOT NULL,
    cost_center_id BIGINT,
    fund_id BIGINT,
    debit_amount NUMERIC(18,2) NOT NULL,
    credit_amount NUMERIC(18,2) NOT NULL,
    narration VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS cfbos_approval_action (
    id BIGSERIAL PRIMARY KEY,
    request_id BIGINT NOT NULL,
    step_order INTEGER NOT NULL,
    action VARCHAR(20) NOT NULL,
    actor_id BIGINT NOT NULL,
    acted_at TIMESTAMP NOT NULL,
    comments TEXT
);

CREATE TABLE IF NOT EXISTS cfbos_approval_request (
    id BIGSERIAL PRIMARY KEY,
    workflow_id BIGINT,
    entity_type VARCHAR(100) NOT NULL,
    entity_id BIGINT NOT NULL,
    current_step INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    submitted_by BIGINT NOT NULL,
    submitted_at TIMESTAMP NOT NULL,
    amount NUMERIC(18,2),
    remarks TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_approval_step (
    id BIGSERIAL PRIMARY KEY,
    workflow_id BIGINT NOT NULL,
    step_order INTEGER NOT NULL,
    approver_role VARCHAR(50) NOT NULL,
    min_amount NUMERIC(18,2),
    max_amount NUMERIC(18,2),
    is_auto_approve BOOLEAN NOT NULL,
    auto_approve_below NUMERIC(18,2),
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_approval_workflow (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    entity_type VARCHAR(100) NOT NULL,
    description TEXT,
    is_active BOOLEAN NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_billing_category (
    id BIGSERIAL PRIMARY KEY,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_billing_exception (
    id BIGSERIAL PRIMARY KEY,
    billing_rule_id BIGINT NOT NULL,
    effective_to DATE NOT NULL,
    approved_by BIGINT,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_billing_rule (
    id BIGSERIAL PRIMARY KEY,
    billing_category_id BIGINT NOT NULL,
    charge_type_id BIGINT NOT NULL,
    billing_schedule_id BIGINT NOT NULL,
    formula_id VARCHAR(30) NOT NULL,
    slab_config_id BIGINT,
    tax_rate_id BIGINT,
    hsn_sac_code_id BIGINT,
    effective_to DATE NOT NULL,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_billing_rule_condition (
    id BIGSERIAL PRIMARY KEY,
    billing_rule_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS cfbos_billing_run (
    id BIGSERIAL PRIMARY KEY,
    billing_schedule_id BIGINT NOT NULL,
    executed_by VARCHAR(50),
    executed_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_billing_run_line (
    id BIGSERIAL PRIMARY KEY,
    billing_run_id BIGINT NOT NULL,
    billing_rule_id BIGINT NOT NULL,
    charge_type_id BIGINT NOT NULL,
    description VARCHAR(255),
    rate NUMERIC(19,4),
    amount NUMERIC(19,4),
    total_amount NUMERIC(19,4),
    created_at TEXT
);

CREATE TABLE IF NOT EXISTS cfbos_billing_schedule (
    id BIGSERIAL PRIMARY KEY,
    created_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_charge_head (
    id BIGSERIAL PRIMARY KEY,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_charge_type (
    id BIGSERIAL PRIMARY KEY,
    charge_head_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_formula (
    id BIGSERIAL PRIMARY KEY,
    description VARCHAR(100) NOT NULL,
    result_type VARCHAR(20) NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_formula_variable (
    id BIGSERIAL PRIMARY KEY,
    formula_id BIGINT NOT NULL,
    variable_name VARCHAR(50) NOT NULL
);

CREATE TABLE IF NOT EXISTS cfbos_slab_config (
    id BIGSERIAL PRIMARY KEY,
    description VARCHAR(100) NOT NULL,
    unit_label BOOLEAN,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_tier_config (
    id BIGSERIAL PRIMARY KEY,
    slab_config_id BIGINT,
    tier_from NUMERIC(18,4) NOT NULL,
    tier_to NUMERIC(18,4),
    rate NUMERIC(18,4) NOT NULL,
    fixed_charge NUMERIC(18,2) NOT NULL,
    tier_order INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS cfbos_expense (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    expense_number VARCHAR(30) NOT NULL,
    expense_date DATE NOT NULL,
    expense_category_id BIGINT NOT NULL,
    description TEXT NOT NULL,
    subtotal NUMERIC(18,2) NOT NULL,
    cgst_amount NUMERIC(18,2) NOT NULL,
    sgst_amount NUMERIC(18,2) NOT NULL,
    igst_amount NUMERIC(18,2) NOT NULL,
    total_tax NUMERIC(18,2) NOT NULL,
    total_amount NUMERIC(18,2) NOT NULL,
    payment_mode VARCHAR(20),
    payment_reference VARCHAR(100),
    vendor_id BIGINT,
    is_recurring BOOLEAN NOT NULL,
    status VARCHAR(20) NOT NULL,
    approval_request_id BIGINT,
    journal_entry_id BIGINT,
    cost_center_id BIGINT,
    fund_id BIGINT,
    base_fields VARCHAR(255),
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_expense_line (
    id BIGSERIAL PRIMARY KEY,
    expense_id BIGINT NOT NULL,
    description VARCHAR(255) NOT NULL,
    account_id BIGINT,
    quantity NUMERIC(18,4) NOT NULL,
    rate NUMERIC(18,4) NOT NULL,
    amount NUMERIC(18,2) NOT NULL,
    hsn_sac_code VARCHAR(10),
    is_taxable BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS cfbos_expense_category (
    id BIGSERIAL PRIMARY KEY,
    parent_id BIGINT NOT NULL,
    account_id BIGINT,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_invoice (
    id BIGSERIAL PRIMARY KEY,
    invoice_number VARCHAR(30) NOT NULL,
    invoice_date DATE NOT NULL,
    due_date DATE NOT NULL,
    community_id BIGINT,
    property_id BIGINT,
    resident_id BIGINT,
    source_module VARCHAR(30),
    source_reference_type VARCHAR(50),
    source_reference_id BIGINT,
    billing_run_id BIGINT,
    invoice_type VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    subtotal NUMERIC(18,2) NOT NULL,
    discount_amount NUMERIC(18,2) NOT NULL,
    taxable_amount NUMERIC(18,2) NOT NULL,
    cgst_amount NUMERIC(18,2) NOT NULL,
    sgst_amount NUMERIC(18,2) NOT NULL,
    igst_amount NUMERIC(18,2) NOT NULL,
    total_tax NUMERIC(18,2) NOT NULL,
    total_amount NUMERIC(18,2) NOT NULL,
    amount_paid NUMERIC(18,2) NOT NULL,
    balance_due NUMERIC(18,2) NOT NULL,
    billing_period_start DATE,
    billing_period_end DATE,
    notes TEXT,
    terms TEXT,
    is_gst_invoice BOOLEAN NOT NULL,
    community_gstin VARCHAR(15),
    journal_entry_id BIGINT,
    base_fields VARCHAR(255),
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_invoice_line (
    id BIGSERIAL PRIMARY KEY,
    invoice_id BIGINT NOT NULL,
    charge_type_id BIGINT,
    description VARCHAR(255) NOT NULL,
    hsn_sac_code VARCHAR(10),
    quantity NUMERIC(18,4) NOT NULL,
    rate NUMERIC(18,4) NOT NULL,
    amount NUMERIC(18,2) NOT NULL,
    discount_amount NUMERIC(18,2) NOT NULL,
    taxable_amount NUMERIC(18,2) NOT NULL,
    cgst_rate NUMERIC(5,2) NOT NULL,
    cgst_amount NUMERIC(18,2) NOT NULL,
    sgst_rate NUMERIC(5,2) NOT NULL,
    sgst_amount NUMERIC(18,2) NOT NULL,
    igst_rate NUMERIC(5,2) NOT NULL,
    igst_amount NUMERIC(18,2) NOT NULL,
    total_amount NUMERIC(18,2) NOT NULL,
    line_order INTEGER NOT NULL,
    billing_run_line_id BIGINT,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_invoice_tax_line (
    id BIGSERIAL PRIMARY KEY,
    invoice_id BIGINT NOT NULL,
    tax_type VARCHAR(10) NOT NULL,
    tax_rate NUMERIC(5,2) NOT NULL,
    taxable_amount NUMERIC(18,2) NOT NULL,
    tax_amount NUMERIC(18,2) NOT NULL,
    hsn_sac_code VARCHAR(10)
);

CREATE TABLE IF NOT EXISTS cfbos_credit_note (
    id BIGSERIAL PRIMARY KEY,
    invoice_id BIGINT NOT NULL,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_credit_note_line (
    id BIGSERIAL PRIMARY KEY,
    credit_note_id BIGINT NOT NULL,
    rate NUMERIC(19,4) NOT NULL,
    amount NUMERIC(19,4),
    total_amount NUMERIC(19,4)
);

CREATE TABLE IF NOT EXISTS cfbos_debit_note (
    id BIGSERIAL PRIMARY KEY,
    invoice_id BIGINT NOT NULL,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_debit_note_line (
    id BIGSERIAL PRIMARY KEY,
    debit_note_id BIGINT NOT NULL,
    amount NUMERIC(19,4),
    total_amount NUMERIC(19,4)
);

CREATE TABLE IF NOT EXISTS cfbos_payment (
    id BIGSERIAL PRIMARY KEY,
    payment_number VARCHAR(30) NOT NULL,
    payment_date DATE NOT NULL,
    resident_id BIGINT NOT NULL,
    property_id BIGINT NOT NULL,
    payment_method VARCHAR(20) NOT NULL,
    payment_mode VARCHAR(10) NOT NULL,
    amount NUMERIC(18,2) NOT NULL,
    applied_amount NUMERIC(18,2) NOT NULL,
    unapplied_amount NUMERIC(18,2) NOT NULL,
    gateway_txn_id BIGINT,
    gateway_reference VARCHAR(100),
    status VARCHAR(20) NOT NULL,
    receipt_id BIGINT,
    journal_entry_id BIGINT,
    remarks TEXT,
    base_fields VARCHAR(255),
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_payment_line (
    id BIGSERIAL PRIMARY KEY,
    payment_id BIGINT NOT NULL,
    invoice_id BIGINT NOT NULL,
    allocated_amount NUMERIC(18,2) NOT NULL,
    allocation_date DATE NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_receipt (
    id BIGSERIAL PRIMARY KEY,
    receipt_number VARCHAR(30) NOT NULL,
    receipt_date DATE NOT NULL,
    payment_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    amount NUMERIC(18,2) NOT NULL,
    payment_method VARCHAR(20) NOT NULL,
    narration TEXT,
    journal_entry_id BIGINT,
    created_by BIGINT,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_refund (
    id BIGSERIAL PRIMARY KEY,
    refund_number VARCHAR(30) NOT NULL,
    refund_date DATE NOT NULL,
    payment_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    amount NUMERIC(18,2) NOT NULL,
    reason TEXT NOT NULL,
    refund_method VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    approval_request_id BIGINT,
    journal_entry_id BIGINT,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_penalty (
    id BIGSERIAL PRIMARY KEY,
    penalty_config_id BIGINT NOT NULL,
    journal_entry_id VARCHAR(50),
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_penalty_config (
    id BIGSERIAL PRIMARY KEY,
    created_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_document_sequence (
    id BIGSERIAL PRIMARY KEY,
    document_type VARCHAR(50) NOT NULL,
    prefix VARCHAR(20) NOT NULL,
    fiscal_year VARCHAR(9) NOT NULL,
    current_value BIGINT NOT NULL,
    padding_length INTEGER NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_hsn_sac_code (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(10) NOT NULL,
    description VARCHAR(255) NOT NULL,
    code_type VARCHAR(3) NOT NULL,
    default_gst_rate NUMERIC(5,2),
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_tax_config (
    id BIGSERIAL PRIMARY KEY,
    community_gstin VARCHAR(15),
    community_state_code VARCHAR(2),
    is_gst_registered BOOLEAN NOT NULL,
    default_gst_rate NUMERIC(5,2) NOT NULL,
    default_cgst_rate NUMERIC(5,2) NOT NULL,
    default_sgst_rate NUMERIC(5,2) NOT NULL,
    financial_year_start_month INTEGER NOT NULL,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_tax_rate (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(50) NOT NULL,
    tax_type VARCHAR(10) NOT NULL,
    rate NUMERIC(5,2) NOT NULL,
    cgst_rate NUMERIC(5,2) NOT NULL,
    sgst_rate NUMERIC(5,2) NOT NULL,
    igst_rate NUMERIC(5,2) NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_tds_rate (
    id BIGSERIAL PRIMARY KEY,
    tds_section_id BIGINT NOT NULL,
    payee_type VARCHAR(20) NOT NULL,
    rate NUMERIC(5,2) NOT NULL,
    surcharge NUMERIC(5,2) NOT NULL,
    cess NUMERIC(5,2) NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    is_active BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS cfbos_tds_section (
    id BIGSERIAL PRIMARY KEY,
    section_code VARCHAR(10) NOT NULL,
    description VARCHAR(255) NOT NULL,
    individual_rate NUMERIC(5,2) NOT NULL,
    company_rate NUMERIC(5,2) NOT NULL,
    threshold_amount NUMERIC(18,2),
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_bank_transactions (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    statement_reference VARCHAR(255),
    statement_type VARCHAR(50) NOT NULL,
    transaction_date DATE NOT NULL,
    value_date DATE,
    amount NUMERIC(15,2) NOT NULL,
    entry_type VARCHAR(255) NOT NULL,
    reference_number VARCHAR(255),
    narration TEXT,
    detected_flat_number VARCHAR(255),
    detected_payer_name VARCHAR(255),
    status VARCHAR(50) NOT NULL,
    matched_invoice_id BIGINT,
    matched_payment_id BIGINT,
    confidence_score DOUBLE PRECISION,
    uploaded_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS cfbos_fund_accounts (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(255) NOT NULL,
    fund_type VARCHAR(50) NOT NULL,
    current_balance NUMERIC(15,2) NOT NULL,
    target_amount NUMERIC(15,2) NOT NULL,
    minimum_reserve_floor NUMERIC(15,2) NOT NULL,
    bank_account_number VARCHAR(255),
    bank_name VARCHAR(255),
    bank_ifsc_code VARCHAR(255),
    active BOOLEAN NOT NULL,
    description VARCHAR(255),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_fund_contributions (
    id BIGSERIAL PRIMARY KEY,
    fund_account_id BIGINT NOT NULL,
    flat_number VARCHAR(255),
    tower VARCHAR(255),
    resident_id BIGINT,
    amount NUMERIC(15,2) NOT NULL,
    period_month INTEGER,
    period_year INTEGER,
    transaction_ref VARCHAR(255),
    status VARCHAR(50) NOT NULL,
    remarks VARCHAR(255),
    credited_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS cfbos_fund_expenditures (
    id BIGSERIAL PRIMARY KEY,
    fund_account_id BIGINT NOT NULL,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    amount NUMERIC(15,2) NOT NULL,
    approved_by_resolution_no VARCHAR(255),
    vendor_id BIGINT,
    vendor_name VARCHAR(255),
    invoice_number VARCHAR(255),
    approved_by_user_id BIGINT,
    disbursed_at TIMESTAMP NOT NULL,
    quotation_attachment_url VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS cfbos_wallet (
    id BIGSERIAL PRIMARY KEY,
    resident_id BIGINT NOT NULL,
    balance NUMERIC(18,2) NOT NULL,
    total_credited NUMERIC(18,2) NOT NULL,
    total_debited NUMERIC(18,2) NOT NULL,
    is_active BOOLEAN NOT NULL,
    version INTEGER,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cfbos_wallet_transaction (
    id BIGSERIAL PRIMARY KEY,
    wallet_id BIGINT NOT NULL,
    transaction_type VARCHAR(20) NOT NULL,
    amount NUMERIC(18,2) NOT NULL,
    balance_after NUMERIC(18,2) NOT NULL,
    reference_type VARCHAR(50),
    reference_id BIGINT,
    narration VARCHAR(255),
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS cfbos_security_deposit (
    id BIGSERIAL PRIMARY KEY,
    resident_id BIGINT NOT NULL,
    property_id BIGINT NOT NULL,
    deposit_type VARCHAR(30) NOT NULL,
    amount NUMERIC(18,2) NOT NULL,
    deposit_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    refund_date DATE,
    refund_amount NUMERIC(18,2),
    deductions NUMERIC(18,2) NOT NULL,
    deduction_reason TEXT,
    receipt_id BIGINT,
    journal_entry_id BIGINT,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_by BIGINT,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS backward_compatibility_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    old_app_version VARCHAR(255),
    current_api_version VARCHAR(255),
    months_old INTEGER,
    json_parsing_successful BOOLEAN,
    unknown_fields_ignored INTEGER,
    missing_fields_handled INTEGER,
    parsing_error VARCHAR(255),
    force_update_prompt_shown BOOLEAN,
    force_update_blocking BOOLEAN,
    app_functional_after_dismiss BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS soak_stability_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    device_model VARCHAR(255),
    test_duration_hours INTEGER,
    simulated_visitor_entries INTEGER,
    qr_scans_processed INTEGER,
    memory_start_mb BIGINT,
    memory_end_mb BIGINT,
    memory_peak_mb BIGINT,
    memory_leak_detected BOOLEAN,
    memory_growth_rate_per_hour DOUBLE PRECISION,
    battery_temp_start_celsius DOUBLE PRECISION,
    battery_temp_peak_celsius DOUBLE PRECISION,
    battery_overheat_detected BOOLEAN,
    sqlite_corrupted BOOLEAN,
    sqlite_integrity_errors INTEGER,
    app_crashes INTEGER,
    anr_events INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS third_party_outage_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    service_name VARCHAR(255),
    injected_http_status INTEGER,
    injected_delay_ms INTEGER,
    injected_error_type VARCHAR(255),
    fallback_channel VARCHAR(50),
    fallback_triggered BOOLEAN,
    fallback_latency_ms INTEGER,
    user_error_message_graceful BOOLEAN,
    user_error_message VARCHAR(255),
    data_loss_prevented BOOLEAN,
    retry_attempted BOOLEAN,
    retry_count INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS bus_boarding_logs (
    id BIGSERIAL PRIMARY KEY,
    bus_route_id BIGINT,
    child_id BIGINT,
    child_name VARCHAR(255),
    community_id VARCHAR(255),
    boarding_date DATE,
    boarding_type VARCHAR(50),
    boarding_status VARCHAR(50),
    boarded_at TIMESTAMP,
    dropped_at TIMESTAMP,
    dropped_confirmed_by VARCHAR(255),
    parent_notified BOOLEAN,
    parent_notified_at TIMESTAMP,
    remarks VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS bus_gate_events (
    id BIGSERIAL PRIMARY KEY,
    bus_route_id BIGINT,
    community_id VARCHAR(255),
    rfid_tag_id VARCHAR(255),
    gate_id VARCHAR(255),
    event_type VARCHAR(50),
    scanned_at TIMESTAMP,
    children_on_board INTEGER,
    children_dropped INTEGER,
    all_parents_notified BOOLEAN,
    notifications_sent_at TIMESTAMP,
    guard_on_duty VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS child_exit_requests (
    id BIGSERIAL PRIMARY KEY,
    child_id BIGINT,
    child_name VARCHAR(255),
    community_id VARCHAR(255),
    flat_number VARCHAR(255),
    tower_name VARCHAR(255),
    exit_type VARCHAR(50),
    status VARCHAR(50),
    escalation_state VARCHAR(50),
    guard_on_duty VARCHAR(255),
    gate_id VARCHAR(255),
    requested_at TIMESTAMP,
    primary_notified_at TIMESTAMP,
    escalated_at TIMESTAMP,
    ivr_triggered_at TIMESTAMP,
    approved_at TIMESTAMP,
    denied_at TIMESTAMP,
    expired_at TIMESTAMP,
    approved_by_guardian_id BIGINT,
    approved_by_name VARCHAR(255),
    approval_method VARCHAR(255),
    companion_name VARCHAR(255),
    companion_phone VARCHAR(255),
    companion_relation VARCHAR(255),
    companion_photo_url VARCHAR(255),
    escalation_timeout_seconds INTEGER,
    total_escalation_attempts INTEGER,
    remarks VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS child_profiles (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    child_name VARCHAR(255),
    date_of_birth DATE,
    age INTEGER,
    flat_number VARCHAR(255),
    tower_name VARCHAR(255),
    photo_url VARCHAR(255),
    school_name VARCHAR(255),
    school_grade VARCHAR(255),
    bus_route_id BIGINT,
    bus_route_code VARCHAR(255),
    exit_lock_enabled BOOLEAN,
    bus_tracking_enabled BOOLEAN,
    status VARCHAR(50),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS exit_escalation_logs (
    id BIGSERIAL PRIMARY KEY,
    exit_request_id BIGINT,
    guardian_id BIGINT,
    guardian_name VARCHAR(255),
    guardian_phone VARCHAR(255),
    method VARCHAR(50),
    outcome VARCHAR(50),
    initiated_at TIMESTAMP,
    responded_at TIMESTAMP,
    response_time_seconds INTEGER,
    attempt_number INTEGER,
    ivr_call_sid VARCHAR(255),
    remarks VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS guardian_authorizations (
    id BIGSERIAL PRIMARY KEY,
    child_id BIGINT,
    community_id VARCHAR(255),
    guardian_name VARCHAR(255),
    guardian_phone VARCHAR(255),
    guardian_email VARCHAR(255),
    relationship VARCHAR(255),
    photo_url VARCHAR(255),
    role VARCHAR(50),
    auth_level VARCHAR(50),
    escalation_order INTEGER,
    ivr_enabled BOOLEAN,
    push_notification_enabled BOOLEAN,
    is_active BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS school_bus_routes (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    route_code VARCHAR(255),
    school_name VARCHAR(255),
    bus_number VARCHAR(255),
    driver_name VARCHAR(255),
    driver_phone VARCHAR(255),
    attendant_name VARCHAR(255),
    attendant_phone VARCHAR(255),
    rfid_tag_id VARCHAR(255),
    morning_pickup_time TIME,
    afternoon_drop_time TIME,
    total_children INTEGER,
    is_active BOOLEAN,
    current_status VARCHAR(50),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS clubhouse.facility_monthly_quotas (
    id BIGSERIAL PRIMARY KEY,
    id VARCHAR(255),
    free_limit SMALLINT NOT NULL,
    free_consumed SMALLINT NOT NULL,
    free_reserved SMALLINT NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS clubhouse.flat_tab_accounts (
    account_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    flat_id BIGINT NOT NULL,
    unit_code VARCHAR(40) NOT NULL,
    credit_limit_paise BIGINT NOT NULL,
    unbilled_tab_paise BIGINT NOT NULL,
    active_holds_paise BIGINT NOT NULL,
    offline_floor_cap_paise BIGINT NOT NULL,
    billing_preference VARCHAR(40) NOT NULL,
    overdue_frozen BOOLEAN NOT NULL,
    pin_hash VARCHAR(128) NOT NULL,
    pin_failed_attempts INTEGER NOT NULL,
    pin_locked_until TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS clubhouse.guest_access_passes (
    pass_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    facility_code VARCHAR(40) NOT NULL,
    flat_id BIGINT NOT NULL,
    unit_code VARCHAR(40) NOT NULL,
    billing_month VARCHAR(7) NOT NULL,
    visit_date DATE NOT NULL,
    guest_name VARCHAR(140) NOT NULL,
    guest_phone VARCHAR(24),
    pricing_tier VARCHAR(30) NOT NULL,
    unit_price_paise BIGINT NOT NULL,
    gst_paise BIGINT NOT NULL,
    total_paise BIGINT NOT NULL,
    jti VARCHAR(64) NOT NULL,
    qr_token text NOT NULL,
    status VARCHAR(30) NOT NULL,
    entry_count INTEGER NOT NULL,
    max_entries INTEGER NOT NULL,
    valid_from TIMESTAMP WITH TIME ZONE NOT NULL,
    valid_until TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS clubhouse.guest_pass_pricing_rules (
    rule_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    facility_code VARCHAR(40) NOT NULL,
    day_category VARCHAR(20) NOT NULL,
    unit_price_paise BIGINT NOT NULL,
    gst_bps INTEGER NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE
);

CREATE TABLE IF NOT EXISTS clubhouse.pos_daily_batches (
    batch_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    terminal_id VARCHAR(60) NOT NULL,
    business_date DATE NOT NULL,
    batch_seq INTEGER NOT NULL,
    order_count INTEGER NOT NULL,
    gross_paise BIGINT NOT NULL,
    gst_paise BIGINT NOT NULL,
    flat_tab_paise BIGINT NOT NULL,
    wallet_paise BIGINT NOT NULL,
    offline_overrun_count INTEGER NOT NULL,
    hash_chain_root VARCHAR(64) NOT NULL,
    erp_status VARCHAR(40) NOT NULL,
    erp_voucher_ref VARCHAR(80) NOT NULL,
    closed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS clubhouse.pos_orders (
    order_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    flat_id BIGINT NOT NULL,
    unit_code VARCHAR(40) NOT NULL,
    terminal_id VARCHAR(60) NOT NULL,
    outlet_name VARCHAR(120) NOT NULL,
    client_tx_uuid VARCHAR(100) NOT NULL,
    challenge_id UUID,
    items_summary VARCHAR(400) NOT NULL,
    subtotal_paise BIGINT NOT NULL,
    gst_paise BIGINT NOT NULL,
    total_paise BIGINT NOT NULL,
    settlement_mode VARCHAR(40) NOT NULL,
    auth_method VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    provisional_offline BOOLEAN NOT NULL,
    offline_overrun BOOLEAN NOT NULL,
    prev_order_hash VARCHAR(64) NOT NULL,
    hash_chain_digest VARCHAR(64) NOT NULL,
    batch_id UUID,
    ordered_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS clubhouse.pos_tab_challenges (
    challenge_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    flat_id BIGINT NOT NULL,
    unit_code VARCHAR(40) NOT NULL,
    terminal_id VARCHAR(60) NOT NULL,
    outlet_name VARCHAR(120) NOT NULL,
    client_tx_uuid VARCHAR(100) NOT NULL,
    subtotal_paise BIGINT NOT NULL,
    gst_paise BIGINT NOT NULL,
    total_paise BIGINT NOT NULL,
    items_summary VARCHAR(400) NOT NULL,
    auth_method VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    approved_by VARCHAR(120),
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS clubhouse.society_holidays (
    id BIGSERIAL PRIMARY KEY,
    id VARCHAR(255),
    holiday_name VARCHAR(120) NOT NULL
);

CREATE TABLE IF NOT EXISTS ev_charger_ocpp_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    charger_id VARCHAR(255),
    flat_number VARCHAR(255),
    vehicle_number VARCHAR(255),
    kwh_consumed DOUBLE PRECISION,
    rate_per_kwh DOUBLE PRECISION,
    total_charge DOUBLE PRECISION,
    wallet_balance DOUBLE PRECISION,
    wallet_deducted BOOLEAN,
    session_started BOOLEAN,
    session_stopped BOOLEAN,
    power_cut_during_charge BOOLEAN,
    session_resumed_after_power_cut BOOLEAN,
    soc_percent INTEGER,
    overstay_detected BOOLEAN,
    overstay_minutes INTEGER,
    overstay_penalty DOUBLE PRECISION,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS guest_pass_quota_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    amenity_name VARCHAR(255),
    flat_number VARCHAR(255),
    free_quota INTEGER,
    used_quota INTEGER,
    quota_exceeded BOOLEAN,
    weekday_price DOUBLE PRECISION,
    weekend_price DOUBLE PRECISION,
    charged_amount DOUBLE PRECISION,
    is_weekend BOOLEAN,
    turnstile_qr_generated BOOLEAN,
    qr_single_use_enforced BOOLEAN,
    qr_expired BOOLEAN,
    qr_expiry_minutes INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS pos_tab_auth_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    flat_number VARCHAR(255),
    order_description VARCHAR(255),
    order_amount DOUBLE PRECISION,
    flat_credit_limit DOUBLE PRECISION,
    current_tab_balance DOUBLE PRECISION,
    credit_limit_exceeded BOOLEAN,
    auth_method VARCHAR(255),
    pin_verified BOOLEAN,
    push_approval_sent BOOLEAN,
    push_approval_received BOOLEAN,
    batch_reconciled BOOLEAN,
    batch_total DOUBLE PRECISION,
    ledger_total DOUBLE PRECISION,
    ledger_matches_batch BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS commerce_dispute (
    id BIGSERIAL PRIMARY KEY,
    dispute_code VARCHAR(64) NOT NULL,
    order_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    channel VARCHAR(32) NOT NULL,
    reason VARCHAR(64) NOT NULL,
    description TEXT NOT NULL,
    requested_resolution VARCHAR(64) NOT NULL,
    claim_amount NUMERIC(12,2) NOT NULL,
    status VARCHAR(32) NOT NULL,
    vendor_response TEXT,
    evidence_urls_json TEXT,
    resolved_at TIMESTAMP WITH TIME ZONE,
    resolution VARCHAR(64),
    admin_note TEXT,
    resolved_by_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS commerce_handover_pass (
    id BIGSERIAL PRIMARY KEY,
    "order" VARCHAR(255),
    pass_code VARCHAR(64) NOT NULL,
    qr_payload TEXT NOT NULL,
    otp VARCHAR(8) NOT NULL,
    fulfillment_type VARCHAR(32) NOT NULL,
    pickup_point VARCHAR(150),
    verified_by_user_id BIGINT,
    verified_at TIMESTAMP WITH TIME ZONE,
    status VARCHAR(32) NOT NULL
);

CREATE TABLE IF NOT EXISTS commerce_order (
    id BIGSERIAL PRIMARY KEY,
    order_number VARCHAR(40) NOT NULL,
    channel VARCHAR(32) NOT NULL,
    buyer_id BIGINT NOT NULL,
    seller_id BIGINT,
    vendor_id VARCHAR(64),
    vendor_name VARCHAR(150),
    community_id BIGINT NOT NULL,
    channel_reference_id VARCHAR(64),
    status VARCHAR(32) NOT NULL,
    subtotal_amount NUMERIC(12,2) NOT NULL,
    discount_amount NUMERIC(12,2),
    delivery_fee NUMERIC(12,2),
    tax_amount NUMERIC(12,2),
    total_amount NUMERIC(12,2) NOT NULL,
    savings_amount NUMERIC(12,2),
    payment_method VARCHAR(32),
    payment_status VARCHAR(32),
    payment_order_id BIGINT,
    fulfillment_type VARCHAR(32),
    delivery_address TEXT,
    pickup_point VARCHAR(150),
    pickup_slot VARCHAR(80),
    handover_otp VARCHAR(8),
    qr_token VARCHAR(120),
    is_escrow_locked BOOLEAN,
    customer_profile_id BIGINT,
    notes TEXT,
    vendor_notes TEXT,
    estimated_delivery_date DATE,
    actual_delivery_at TIMESTAMP,
    cancellation_reason VARCHAR(300),
    invoice_document_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS commerce_order_item (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    product_id VARCHAR(64),
    variant_id VARCHAR(64),
    sku VARCHAR(64),
    title VARCHAR(200) NOT NULL,
    pack_size VARCHAR(50),
    unit_price NUMERIC(12,2) NOT NULL,
    quantity INTEGER NOT NULL,
    tax_rate NUMERIC(5,2),
    tax_amount NUMERIC(12,2),
    total_price NUMERIC(12,2) NOT NULL,
    image_url TEXT
);

CREATE TABLE IF NOT EXISTS commerce_payment (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    payment_ref VARCHAR(80) NOT NULL,
    gateway VARCHAR(32) NOT NULL,
    payment_method VARCHAR(32) NOT NULL,
    amount NUMERIC(12,2) NOT NULL,
    currency VARCHAR(8) NOT NULL,
    status VARCHAR(32) NOT NULL,
    gateway_signature TEXT,
    razorpay_order_id VARCHAR(80),
    razorpay_payment_id VARCHAR(80),
    failure_reason VARCHAR(300),
    captured_at VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS commerce_review (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    channel VARCHAR(32) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id VARCHAR(64) NOT NULL,
    rating INTEGER NOT NULL,
    quality_score INTEGER,
    on_time_score INTEGER,
    comment TEXT,
    photos_json TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS commerce_settlement (
    id BIGSERIAL PRIMARY KEY,
    settlement_number VARCHAR(64) NOT NULL,
    vendor_id VARCHAR(64),
    seller_id BIGINT,
    community_id BIGINT NOT NULL,
    cycle_start_date TIMESTAMP WITH TIME ZONE NOT NULL,
    cycle_end_date TIMESTAMP WITH TIME ZONE NOT NULL,
    total_orders_count INTEGER NOT NULL,
    gross_amount NUMERIC(12,2) NOT NULL,
    platform_fee NUMERIC(12,2) NOT NULL,
    deductions NUMERIC(12,2) NOT NULL,
    net_payout NUMERIC(12,2) NOT NULL,
    status VARCHAR(32) NOT NULL,
    payout_utr VARCHAR(64),
    payout_date TIMESTAMP WITH TIME ZONE,
    processed_at TIMESTAMP WITH TIME ZONE,
    admin_note VARCHAR(300),
    bank_account_number VARCHAR(40),
    bank_ifsc VARCHAR(20),
    upi_id VARCHAR(80),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_idempotency_log (
    idempotency_key VARCHAR(128) PRIMARY KEY,
    request_hash VARCHAR(64) NOT NULL,
    endpoint_path VARCHAR(255) NOT NULL,
    http_method VARCHAR(16) NOT NULL,
    response_status INTEGER,
    response_body TEXT,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS agm_voting_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    voting_model VARCHAR(50),
    total_eligible_flats INTEGER,
    quorum_threshold_percent INTEGER,
    current_vote_count INTEGER,
    quorum_met BOOLEAN,
    poll_opened BOOLEAN,
    defaulter_blocked BOOLEAN,
    defaulter_dues_amount DOUBLE PRECISION,
    secret_ballot_anonymous BOOLEAN,
    vote_traceable_to_flat BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS classifieds_moderation_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    geo_scope VARCHAR(50),
    post_title VARCHAR(255),
    image_uploaded BOOLEAN,
    image_original_size_bytes BIGINT,
    image_compressed_size_bytes BIGINT,
    compression_ratio DOUBLE PRECISION,
    profanity_detected BOOLEAN,
    detected_profanity VARCHAR(255),
    phishing_link_detected BOOLEAN,
    detected_link VARCHAR(255),
    post_blocked BOOLEAN,
    auto_moderated BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS directory_privacy_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    field_name VARCHAR(255),
    configured_visibility VARCHAR(50),
    visible_in_neighbor_search BOOLEAN,
    visible_in_mc_dashboard BOOLEAN,
    visible_in_club_directory BOOLEAN,
    leaked_in_json_response BOOLEAN,
    leaked_endpoint VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.flat_attendance_session (
    id BIGSERIAL PRIMARY KEY,
    contract_id BIGINT NOT NULL,
    work_date DATE NOT NULL,
    attendance_status VARCHAR(20) NOT NULL,
    scheduled_minutes INTEGER NOT NULL,
    society_dwell_minutes INTEGER,
    pro_rata_multiplier NUMERIC(3,2) NOT NULL,
    resident_override_status VARCHAR(20),
    override_reason VARCHAR(255),
    reconciled_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.flat_staff_contract (
    id BIGSERIAL PRIMARY KEY,
    affiliation_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    flat_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    service_type VARCHAR(30) NOT NULL,
    days_of_week_mask INTEGER NOT NULL,
    scheduled_start_time TIME NOT NULL,
    scheduled_end_time TIME NOT NULL,
    monthly_stipend NUMERIC(10,2) NOT NULL,
    leave_allowance_per_month INTEGER NOT NULL,
    deduction_policy VARCHAR(30) NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.global_staff_profile (
    id BIGSERIAL PRIMARY KEY,
    staff_uuid VARCHAR(64) NOT NULL,
    phone_hash VARCHAR(64) NOT NULL,
    masked_phone VARCHAR(20) NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    primary_category VARCHAR(30) NOT NULL,
    aggregate_rating NUMERIC(3,2) NOT NULL,
    rating_sample_size INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.society_staff_affiliation (
    id BIGSERIAL PRIMARY KEY,
    staff_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    local_badge_id VARCHAR(32) NOT NULL,
    current_gate_state VARCHAR(10) NOT NULL,
    last_gate_event_at TIMESTAMP,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.staff_monthly_salary_ledger (
    id BIGSERIAL PRIMARY KEY,
    contract_id BIGINT NOT NULL,
    billing_month VARCHAR(7) NOT NULL,
    calendar_days INTEGER NOT NULL,
    scheduled_working_days INTEGER NOT NULL,
    present_days INTEGER NOT NULL,
    paid_leave_days INTEGER NOT NULL,
    unpaid_absence_days INTEGER NOT NULL,
    base_stipend NUMERIC(10,2) NOT NULL,
    pro_rata_deduction NUMERIC(10,2) NOT NULL,
    net_payable NUMERIC(10,2) NOT NULL,
    payment_status VARCHAR(20) NOT NULL,
    calculated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS cutoff_vacation_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    subscription_type VARCHAR(255),
    vendor_name VARCHAR(255),
    cutoff_time VARCHAR(255),
    order_modification_time VARCHAR(255),
    before_cutoff BOOLEAN,
    modification_accepted BOOLEAN,
    vacation_mode_enabled BOOLEAN,
    vacation_start_date VARCHAR(255),
    vacation_end_date VARCHAR(255),
    skipped_days INTEGER,
    skipped_days_billed BOOLEAN,
    billing_correct BOOLEAN,
    expected_amount DOUBLE PRECISION,
    actual_amount DOUBLE PRECISION,
    variance_amount DOUBLE PRECISION,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS rider_batching_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    rider_name VARCHAR(255),
    total_packages INTEGER,
    flats_to_deliver INTEGER,
    batch_check_in_completed BOOLEAN,
    individual_notifications_sent INTEGER,
    notifications_delivered INTEGER,
    notifications_failed INTEGER,
    partial_exit_allowed BOOLEAN,
    packages_delivered INTEGER,
    packages_returned INTEGER,
    reconciliation_correct BOOLEAN,
    reconciliation_mismatch VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS wallet_refund_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    wallet_balance_before DOUBLE PRECISION,
    wallet_balance_after DOUBLE PRECISION,
    order_amount DOUBLE PRECISION,
    refund_amount DOUBLE PRECISION,
    batch_run_time VARCHAR(255),
    low_balance_alert_sent BOOLEAN,
    subscription_paused BOOLEAN,
    auto_refund_triggered BOOLEAN,
    refund_delay_ms INTEGER,
    vendor_action VARCHAR(255),
    refund_reason VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS dm_app_upgrade_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    from_version VARCHAR(255),
    to_version VARCHAR(255),
    device_model VARCHAR(255),
    platform VARCHAR(255),
    sqlite_records_before INTEGER,
    sqlite_records_after INTEGER,
    data_loss BOOLEAN,
    records_lost INTEGER,
    data_loss_detail VARCHAR(255),
    offline_queue_preserved BOOLEAN,
    queued_items_before INTEGER,
    queued_items_after INTEGER,
    queued_items_synced_post_upgrade INTEGER,
    schema_migration_successful BOOLEAN,
    schema_migration_error VARCHAR(255),
    upgrade_duration_ms BIGINT,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS dm_bulk_onboarding_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    csv_file_name VARCHAR(255),
    total_rows INTEGER,
    valid_rows INTEGER,
    invalid_rows INTEGER,
    duplicate_rows INTEGER,
    malformed_phone_numbers INTEGER,
    duplicate_flats INTEGER,
    special_character_issues INTEGER,
    missing_mandatory_fields INTEGER,
    import_duration_ms BIGINT,
    rollback_on_error BOOLEAN,
    rows_imported INTEGER,
    rows_skipped INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    sample_errors VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS dm_localization_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    language VARCHAR(255),
    language_code VARCHAR(255),
    screen_name VARCHAR(255),
    device_model VARCHAR(255),
    screen_width_dp INTEGER,
    font_scale DOUBLE PRECISION,
    text_truncated BOOLEAN,
    truncated_element VARCHAR(255),
    button_wrapped BOOLEAN,
    wrapped_button_label VARCHAR(255),
    layout_broken BOOLEAN,
    layout_issue_description VARCHAR(255),
    audio_prompt_tested BOOLEAN,
    audio_prompt_played BOOLEAN,
    audio_prompt_language VARCHAR(255),
    audio_prompt_duration_ms INTEGER,
    rtl_layout_correct BOOLEAN,
    total_strings INTEGER,
    translated_strings INTEGER,
    missing_translations INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS cctv_forensics_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    camera_id VARCHAR(255),
    camera_location VARCHAR(255),
    retention_days INTEGER,
    footage_encrypted BOOLEAN,
    access_logged BOOLEAN,
    access_requested_by VARCHAR(255),
    access_approved_by VARCHAR(255),
    watermarked BOOLEAN,
    tamper_detected BOOLEAN,
    chain_of_custody_maintained BOOLEAN,
    export_format VARCHAR(255),
    hash_verified BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS dpdp_consent_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    data_category VARCHAR(255),
    consent_purpose VARCHAR(255),
    consent_collected BOOLEAN,
    consent_withdrawable BOOLEAN,
    data_minimized BOOLEAN,
    retention_policy_enforced BOOLEAN,
    retention_days INTEGER,
    actual_retention_days INTEGER,
    erasure_completed BOOLEAN,
    child_data_protected BOOLEAN,
    child_age INTEGER,
    parental_consent_obtained BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS security_audit_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    endpoint VARCHAR(255),
    http_method VARCHAR(255),
    attack_vector VARCHAR(255),
    input_sanitized BOOLEAN,
    sql_injection_blocked BOOLEAN,
    xss_blocked BOOLEAN,
    rate_limit_enforced BOOLEAN,
    requests_per_minute INTEGER,
    rate_limit_threshold INTEGER,
    jwt_validated BOOLEAN,
    role_escalation_blocked BOOLEAN,
    vulnerability_severity VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS custom_email_template (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(255) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    html TEXT,
    css TEXT,
    layout_json TEXT,
    generated_css TEXT,
    status VARCHAR(20) NOT NULL,
    category VARCHAR(50),
    module_key VARCHAR(50),
    menu_key VARCHAR(50),
    menu_label VARCHAR(100),
    sub_menu_key VARCHAR(50),
    sub_menu_label VARCHAR(100),
    use_case VARCHAR(100),
    trigger_key VARCHAR(100),
    template_key VARCHAR(100),
    theme_name VARCHAR(100),
    theme_json TEXT,
    version INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS email_theme_config (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(255) NOT NULL,
    theme_json TEXT NOT NULL,
    is_default BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS gate_lockdown_log (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    incident_id BIGINT,
    lockdown_directive VARCHAR(30) NOT NULL,
    affected_gates VARCHAR(200),
    reason VARCHAR(255),
    initiated_by_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sos_dispatch (
    id BIGSERIAL PRIMARY KEY,
    incident_id BIGINT NOT NULL,
    guard_id BIGINT NOT NULL,
    dispatched_at TIMESTAMP NOT NULL,
    acknowledged_at TIMESTAMP,
    arrived_at TIMESTAMP,
    response_duration_seconds BIGINT,
    is_sla_breached BOOLEAN NOT NULL,
    guard_notes VARCHAR(500)
);

CREATE TABLE IF NOT EXISTS sos_incident (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    flat_number VARCHAR(30),
    building_block VARCHAR(50),
    emergency_type VARCHAR(30) NOT NULL,
    severity VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    latitude DOUBLE PRECISION,
    longitude DOUBLE PRECISION,
    location_details VARCHAR(200),
    notes VARCHAR(500),
    lockdown_initiated BOOLEAN NOT NULL,
    sla_target_seconds INTEGER NOT NULL,
    idempotency_key VARCHAR(64),
    ingest_channel VARCHAR(24) NOT NULL,
    siren_override BOOLEAN NOT NULL,
    nearest_guard_id BIGINT,
    triggered_at TIMESTAMP NOT NULL,
    acknowledged_at TIMESTAMP,
    arrived_at TIMESTAMP,
    resolved_at TIMESTAMP,
    resolution_notes VARCHAR(500),
    resolved_by_id BIGINT
);

CREATE TABLE IF NOT EXISTS erp_invoice_test_cases (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    flat_number VARCHAR(255),
    move_in_date DATE,
    billing_period_start DATE,
    billing_period_end DATE,
    total_days_in_month INTEGER,
    occupied_days INTEGER,
    full_month_amount NUMERIC(19,4),
    pro_rata_amount NUMERIC(19,4),
    gst_rate NUMERIC(19,4),
    gst_amount NUMERIC(19,4),
    gst_exempt BOOLEAN,
    gst_exemption_reason VARCHAR(255),
    late_fee_rate NUMERIC(19,4),
    late_fee_amount NUMERIC(19,4),
    compound_interest BOOLEAN,
    overdue_days INTEGER,
    total_expected NUMERIC(19,4),
    total_actual NUMERIC(19,4),
    variance NUMERIC(19,4),
    manual_waiver_applied BOOLEAN,
    waiver_approved_by VARCHAR(255),
    waiver_reason VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS erp_maker_checker_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    expense_description VARCHAR(255),
    expense_amount NUMERIC(19,4),
    maker_role VARCHAR(255),
    maker_name VARCHAR(255),
    checker_role VARCHAR(255),
    checker_name VARCHAR(255),
    final_approver_role VARCHAR(255),
    final_approver_name VARCHAR(255),
    approval_chain VARCHAR(50),
    maker_approved BOOLEAN,
    checker_approved BOOLEAN,
    final_approved BOOLEAN,
    auto_escalated BOOLEAN,
    escalation_hours INTEGER,
    tally_ledger_name VARCHAR(255),
    tally_voucher_type VARCHAR(255),
    debit_total NUMERIC(19,4),
    credit_total NUMERIC(19,4),
    balance_difference NUMERIC(19,4),
    double_entry_valid BOOLEAN,
    export_format VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS erp_payment_webhook_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    transaction_id VARCHAR(255),
    gateway_name VARCHAR(255),
    amount NUMERIC(19,4),
    webhook_status VARCHAR(255),
    payment_initiated_at TIMESTAMP,
    webhook_received_at TIMESTAMP,
    webhook_delay_seconds BIGINT,
    duplicate_callback_count INTEGER,
    idempotency_handled BOOLEAN,
    wallet_auto_adjusted BOOLEAN,
    wallet_balance_before NUMERIC(19,4),
    wallet_balance_after NUMERIC(19,4),
    bounce_type VARCHAR(50),
    bounce_reason VARCHAR(255),
    auto_reversal_triggered BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.event_activity_registrations (
    id BIGSERIAL PRIMARY KEY,
    program_id BIGINT NOT NULL,
    community_id BIGINT,
    user_id BIGINT NOT NULL,
    head_count INTEGER,
    registration_type VARCHAR(30),
    primary_name VARCHAR(200),
    primary_email VARCHAR(200),
    primary_phone VARCHAR(50),
    gotram VARCHAR(100),
    participant_data TEXT,
    custom_data TEXT,
    idempotency_key VARCHAR(100),
    waitlist_position INTEGER,
    decision_reason VARCHAR(500),
    approved_by BIGINT,
    approved_at TIMESTAMP,
    status VARCHAR(50),
    registered_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.event_auction_bid (
    id BIGSERIAL PRIMARY KEY,
    item_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    event_id BIGINT,
    bidder_user_id BIGINT,
    bidder_name VARCHAR(200) NOT NULL,
    amount NUMERIC(12,2) NOT NULL,
    bid_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.event_auction_item (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    event_id BIGINT,
    name VARCHAR(200) NOT NULL,
    description TEXT,
    category VARCHAR(100),
    base_price NUMERIC(12,2) NOT NULL,
    current_bid NUMERIC(12,2) NOT NULL,
    min_increment NUMERIC(12,2) NOT NULL,
    image_emoji VARCHAR(10),
    image_url VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    sort_order INTEGER NOT NULL,
    bid_count INTEGER NOT NULL,
    leader_name VARCHAR(200),
    closed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS event_booking_registrations (
    id BIGSERIAL PRIMARY KEY,
    reg_code VARCHAR(100),
    activity_id VARCHAR(100),
    main_event_id BIGINT,
    activity_title VARCHAR(255) NOT NULL,
    category VARCHAR(50),
    pass_type VARCHAR(100),
    user_id BIGINT,
    community_id BIGINT,
    participant_name VARCHAR(255) NOT NULL,
    gotram VARCHAR(100),
    attending_devotees TEXT,
    members_json TEXT,
    devotee_count INTEGER,
    event_date VARCHAR(50),
    event_time VARCHAR(100),
    venue VARCHAR(255),
    booking_fee DOUBLE PRECISION,
    payment_status VARCHAR(30),
    payment_receipt_url VARCHAR(1000),
    transaction_id VARCHAR(100),
    payment_method VARCHAR(50),
    payment_order_id BIGINT,
    status VARCHAR(30),
    qr_code_url VARCHAR(500),
    registration_source VARCHAR(20) NOT NULL,
    registered_by BIGINT,
    override_used BOOLEAN NOT NULL,
    override_reason TEXT,
    phone VARCHAR(50),
    email VARCHAR(255),
    ticket_type VARCHAR(30),
    notes TEXT,
    agreed BOOLEAN,
    checked_in BOOLEAN,
    checked_in_at TIMESTAMP,
    cancellation_reason VARCHAR(500),
    cancelled_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS event_community (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(3000),
    type VARCHAR(30),
    start_date DATE NOT NULL,
    end_date DATE,
    start_time TIME,
    end_time TIME,
    location_type VARCHAR(20),
    location VARCHAR(300),
    price_type VARCHAR(10),
    price DOUBLE PRECISION,
    capacity INTEGER,
    image_url VARCHAR(500),
    image_media_external_id VARCHAR(255),
    organizer_name VARCHAR(200),
    organizer_contact VARCHAR(200),
    venue_id BIGINT,
    venue VARCHAR(200),
    city VARCHAR(100),
    category VARCHAR(100),
    status VARCHAR(20),
    payment_modes VARCHAR(255),
    upi_id VARCHAR(100),
    scanner_url VARCHAR(500),
    scanner_media_external_id VARCHAR(255),
    notes VARCHAR(3000),
    contacts_json VARCHAR(3000),
    payment_instructions VARCHAR(2000),
    ticket_types_json TEXT,
    max_attendees INTEGER,
    registration_deadline DATE,
    draft_step INTEGER,
    created_by BIGINT NOT NULL,
    updated_by BIGINT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS event_competitions (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    main_event_id BIGINT,
    name VARCHAR(200) NOT NULL,
    category VARCHAR(150) NOT NULL,
    age_group VARCHAR(100),
    date DATE,
    start_time TIME,
    reg_deadline DATE,
    fee NUMERIC(10,2),
    is_free BOOLEAN,
    max_participants INTEGER,
    venue VARCHAR(200),
    rules VARCHAR(1500),
    is_team_event BOOLEAN,
    team_size INTEGER,
    needs_registration BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS event_competition_age_groups (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS event_competition_categories (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS event_contacts (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    community_id BIGINT,
    contact_code VARCHAR(100),
    name VARCHAR(150) NOT NULL,
    phone VARCHAR(50),
    email VARCHAR(100),
    role VARCHAR(100),
    notes VARCHAR(1000),
    display_order INTEGER NOT NULL,
    is_primary BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    created_by BIGINT NOT NULL,
    updated_by BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS event_cultural_categories (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS event_cultural_events (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    main_event_id BIGINT,
    name VARCHAR(200) NOT NULL,
    category VARCHAR(150) NOT NULL,
    perf_type VARCHAR(150),
    age_group VARCHAR(100),
    date DATE,
    start_time TIME,
    duration INTEGER,
    stage VARCHAR(200),
    requirements VARCHAR(1000),
    has_backtrack BOOLEAN,
    has_live_music BOOLEAN,
    needs_registration BOOLEAN,
    status VARCHAR(20) NOT NULL,
    capacity INTEGER,
    sort_order INTEGER,
    reg_deadline VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS event_cultural_performance_types (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS event_donation (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    donor_name VARCHAR(200) NOT NULL,
    donor_email VARCHAR(200),
    donor_phone VARCHAR(50),
    flat_number VARCHAR(50),
    amount DOUBLE PRECISION NOT NULL,
    payment_method VARCHAR(30),
    transaction_ref VARCHAR(100),
    note VARCHAR(500),
    anonymous BOOLEAN,
    community_id BIGINT NOT NULL,
    recorded_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.event_expense (
    id BIGSERIAL PRIMARY KEY,
    event VARCHAR(255),
    description VARCHAR(500) NOT NULL,
    category VARCHAR(100),
    amount DOUBLE PRECISION NOT NULL,
    vendor_name VARCHAR(200),
    receipt_url VARCHAR(500),
    expense_date DATE,
    expense_status VARCHAR(20),
    community_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    status VARCHAR(30),
    created_by_id BIGINT,
    created_by_name VARCHAR(200),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS event_family_members (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT,
    community_id BIGINT,
    event_id BIGINT,
    name VARCHAR(150) NOT NULL,
    relation VARCHAR(60),
    age INTEGER,
    gender VARCHAR(20),
    avatar VARCHAR(20),
    gothram VARCHAR(100),
    nakshatram VARCHAR(100),
    rasi VARCHAR(100),
    status VARCHAR(30),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS event_gallery_item (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    url VARCHAR(500) NOT NULL,
    media_external_id VARCHAR(255),
    thumbnail_url VARCHAR(500),
    media_type VARCHAR(20),
    album_name VARCHAR(100),
    day_tag VARCHAR(100),
    category VARCHAR(100),
    caption VARCHAR(300),
    featured BOOLEAN,
    sort_order INTEGER,
    community_id BIGINT NOT NULL,
    uploaded_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.event_invoice (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_by BIGINT,
    invoice_number VARCHAR(100),
    vendor_name VARCHAR(200) NOT NULL,
    invoice_date DATE,
    due_date DATE,
    amount NUMERIC(12,2) NOT NULL,
    tax_amount NUMERIC(12,2) NOT NULL,
    total_amount NUMERIC(12,2) NOT NULL,
    category VARCHAR(50),
    status VARCHAR(20),
    invoice_url VARCHAR(500),
    file_id BIGINT,
    notes TEXT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS event_lunch_dinners (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    main_event_id BIGINT,
    name VARCHAR(200) NOT NULL,
    meal_type VARCHAR(100) NOT NULL,
    date DATE,
    start_time TIME,
    end_time TIME,
    venue VARCHAR(200),
    target_plates INTEGER,
    caterer VARCHAR(200),
    diet_type VARCHAR(100),
    fee NUMERIC(10,2),
    is_free BOOLEAN,
    needs_registration BOOLEAN,
    notes VARCHAR(1000),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.event_meal_registrations (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    lunch_dinner_id BIGINT,
    community_id BIGINT,
    user_id BIGINT NOT NULL,
    meal_date DATE NOT NULL,
    meal_type VARCHAR(10) NOT NULL,
    head_count INTEGER,
    dietary_pref VARCHAR(20),
    allergies VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS event_media_category (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    sort_order INTEGER,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS event_media_day (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    label VARCHAR(100) NOT NULL,
    sort_order INTEGER,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS event_pooja_schedule (
    id BIGSERIAL PRIMARY KEY,
    pooja_id BIGINT NOT NULL,
    community_id BIGINT,
    schedule_date DATE NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME,
    family_capacity INTEGER NOT NULL,
    devotee_capacity INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    notes VARCHAR(500),
    time_slot_config_id BIGINT,
    next_token_seq INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS event_pooja_sevas (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    main_event_id BIGINT,
    pooja_type_id BIGINT,
    name VARCHAR(200) NOT NULL,
    type VARCHAR(150) NOT NULL,
    date DATE,
    end_date DATE,
    multi_day BOOLEAN,
    start_time TIME,
    end_time TIME,
    duration INTEGER,
    mandap VARCHAR(200),
    pandit VARCHAR(200),
    slots INTEGER,
    fee NUMERIC(10,2),
    is_free BOOLEAN,
    needs_registration BOOLEAN,
    notes VARCHAR(1000),
    booking_open TIMESTAMP,
    booking_close TIMESTAMP,
    max_devotees_per_booking INTEGER,
    prasadam_available BOOLEAN,
    sankalpam_required BOOLEAN,
    approval_required BOOLEAN,
    status VARCHAR(20),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS event_pooja_slot_reservation (
    id BIGSERIAL PRIMARY KEY,
    schedule_id BIGINT NOT NULL,
    community_id BIGINT,
    user_id BIGINT NOT NULL,
    registration_id BIGINT,
    reserved_family_count INTEGER NOT NULL,
    reserved_devotee_count INTEGER NOT NULL,
    status VARCHAR(30) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    idempotency_key VARCHAR(100),
    token_number INTEGER,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS event_pooja_user_registrations (
    id BIGSERIAL PRIMARY KEY,
    reg_code VARCHAR(100) NOT NULL,
    event_id BIGINT,
    user_id BIGINT,
    community_id BIGINT,
    participant_name VARCHAR(255) NOT NULL,
    gotram VARCHAR(100),
    phone VARCHAR(50),
    email VARCHAR(255),
    flat_no VARCHAR(100),
    devotee_count INTEGER,
    attending_devotees TEXT,
    pooja_slot_name VARCHAR(255),
    pooja_slot_date VARCHAR(50),
    pooja_slot_time VARCHAR(100),
    venue VARCHAR(255),
    mandap VARCHAR(255),
    pandit_name VARCHAR(255),
    category VARCHAR(100),
    booking_fee DOUBLE PRECISION,
    payment_status VARCHAR(50),
    payment_method VARCHAR(100),
    transaction_id VARCHAR(255),
    payment_receipt_url TEXT,
    prasadam_mode VARCHAR(50),
    status VARCHAR(50),
    qr_code_url TEXT,
    notes TEXT,
    schedule_id BIGINT,
    reservation_id BIGINT,
    pooja_seva_time_slots_id BIGINT,
    pooja_seva_id BIGINT,
    token_number INTEGER,
    registration_source VARCHAR(20) NOT NULL,
    registered_by BIGINT,
    override_used BOOLEAN NOT NULL,
    override_reason TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS event_program (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    day_label VARCHAR(100),
    day_date DATE,
    title VARCHAR(200) NOT NULL,
    program_type VARCHAR(50),
    start_time TIME,
    duration VARCHAR(30),
    venue VARCHAR(200),
    performer VARCHAR(200),
    judge VARCHAR(200),
    sort_order INTEGER,
    capacity INTEGER,
    requires_registration BOOLEAN NOT NULL,
    requires_approval BOOLEAN NOT NULL,
    allow_waitlist BOOLEAN NOT NULL,
    max_per_registration INTEGER NOT NULL,
    community_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.event_scheduled_notification (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    type VARCHAR(50) NOT NULL,
    channels VARCHAR(200),
    send_now BOOLEAN,
    scheduled_at TIMESTAMP,
    repeat_mode VARCHAR(50),
    custom_repeat_days INTEGER,
    send_to_all BOOLEAN,
    recipient_ids_json TEXT,
    custom_message TEXT,
    status VARCHAR(30),
    recipients_count INTEGER,
    sent_at TIMESTAMP,
    community_id BIGINT,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.event_sponsor (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    sponsor_tier VARCHAR(30),
    tier VARCHAR(50),
    amount_pledged DOUBLE PRECISION,
    amount_received DOUBLE PRECISION,
    logo_url VARCHAR(500),
    contact_name VARCHAR(200),
    contact_phone VARCHAR(50),
    contact_email VARCHAR(200),
    sponsor_status VARCHAR(20),
    community_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    status VARCHAR(30),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.event_task (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    title VARCHAR(300) NOT NULL,
    description VARCHAR(1000),
    priority VARCHAR(20),
    phase VARCHAR(80),
    assignee_name VARCHAR(200),
    assignee_id BIGINT,
    due_date DATE,
    done BOOLEAN,
    community_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS event_ticket_categories (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    community_id BIGINT,
    ticket_code VARCHAR(100),
    name VARCHAR(150) NOT NULL,
    price DOUBLE PRECISION NOT NULL,
    capacity INTEGER,
    seats INTEGER,
    description VARCHAR(1000),
    display_order INTEGER NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS event_ticket_category_names (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500),
    display_order INTEGER NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS event_venues (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    code VARCHAR(50),
    address VARCHAR(500),
    city VARCHAR(100),
    state VARCHAR(100),
    postal_code VARCHAR(30),
    capacity INTEGER,
    amenities TEXT,
    gate_info VARCHAR(255),
    map_coordinates VARCHAR(100),
    contact_person VARCHAR(150),
    contact_phone VARCHAR(50),
    community_id BIGINT,
    status VARCHAR(30),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.event_volunteer (
    id BIGSERIAL PRIMARY KEY,
    event VARCHAR(255),
    user_id BIGINT NOT NULL,
    community_event VARCHAR(255),
    user_id BIGINT NOT NULL,
    user_name VARCHAR(200),
    role VARCHAR(100),
    zone VARCHAR(100),
    volunteer_status VARCHAR(20),
    shift VARCHAR(100),
    status VARCHAR(20),
    check_in_time TIMESTAMP,
    check_out_time TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS finance_business_expense (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(24),
    status VARCHAR(30),
    vendor_id BIGINT,
    vendor_name VARCHAR(160),
    doc_date DATE NOT NULL,
    due_date DATE,
    notes text,
    terms text,
    tax_inclusive BOOLEAN NOT NULL,
    currency VARCHAR(8),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS finance_credit_note (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(24),
    status VARCHAR(30),
    customer_id BIGINT,
    customer_name VARCHAR(160),
    doc_date DATE NOT NULL,
    due_date DATE,
    notes text,
    terms text,
    tax_inclusive BOOLEAN NOT NULL,
    currency VARCHAR(8),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS finance_debit_note (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(24),
    status VARCHAR(30),
    vendor_id BIGINT,
    vendor_name VARCHAR(160),
    doc_date DATE NOT NULL,
    due_date DATE,
    notes text,
    terms text,
    tax_inclusive BOOLEAN NOT NULL,
    currency VARCHAR(8),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS finance_documents (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(24),
    type VARCHAR(16) NOT NULL,
    status VARCHAR(30),
    customer_id BIGINT,
    customer_name VARCHAR(160),
    doc_date DATE NOT NULL,
    due_date DATE,
    notes text,
    terms text,
    tax_inclusive BOOLEAN NOT NULL,
    currency VARCHAR(8),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS finance_document_lines (
    id BIGSERIAL PRIMARY KEY,
    document_id BIGINT NOT NULL,
    item VARCHAR(200),
    description VARCHAR(400),
    qty INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS finance_estimate (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(24),
    status VARCHAR(30),
    customer_id BIGINT,
    customer_name VARCHAR(160),
    doc_date DATE NOT NULL,
    due_date DATE,
    notes text,
    terms text,
    tax_inclusive BOOLEAN NOT NULL,
    currency VARCHAR(8),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS finance_invoice (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    code VARCHAR(24),
    status VARCHAR(30),
    customer_id BIGINT,
    customer_name VARCHAR(160),
    doc_date DATE NOT NULL,
    due_date DATE,
    notes text,
    terms text,
    tax_inclusive BOOLEAN NOT NULL,
    currency VARCHAR(8),
    payment_recorded_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS finance_purchase (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(24),
    status VARCHAR(30),
    vendor_id BIGINT,
    vendor_name VARCHAR(160),
    doc_date DATE NOT NULL,
    due_date DATE,
    notes text,
    terms text,
    tax_inclusive BOOLEAN NOT NULL,
    currency VARCHAR(8),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS finance_purchase_order (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(24),
    status VARCHAR(30),
    vendor_id BIGINT,
    vendor_name VARCHAR(160),
    doc_date DATE NOT NULL,
    due_date DATE,
    notes text,
    terms text,
    tax_inclusive BOOLEAN NOT NULL,
    currency VARCHAR(8),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS finance_receipts (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(24),
    receipt_type VARCHAR(12) NOT NULL,
    customer_id BIGINT,
    customer_name VARCHAR(160),
    receipt_date DATE NOT NULL,
    amount NUMERIC(14,2),
    payment_mode VARCHAR(40),
    reference VARCHAR(120),
    notes text,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS finance_sales_order (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(24),
    status VARCHAR(30),
    customer_id BIGINT,
    customer_name VARCHAR(160),
    doc_date DATE NOT NULL,
    due_date DATE,
    notes text,
    terms text,
    tax_inclusive BOOLEAN NOT NULL,
    currency VARCHAR(8),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS finance_vendors (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(160) NOT NULL,
    contact_person VARCHAR(160),
    email VARCHAR(160),
    phone VARCHAR(40),
    gstin VARCHAR(20),
    pan VARCHAR(20),
    address VARCHAR(300),
    city VARCHAR(80),
    state VARCHAR(80),
    pincode VARCHAR(20),
    status VARCHAR(20),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS ledger_customers (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(160) NOT NULL,
    email VARCHAR(160),
    phone VARCHAR(40),
    gst_type VARCHAR(40),
    gstin VARCHAR(20),
    currency VARCHAR(8),
    opening_balance NUMERIC(14,2),
    balance_type VARCHAR(4),
    starts_from DATE,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS society_vendor_bill (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    bill_number VARCHAR(40),
    vendor_id VARCHAR(40),
    vendor_name VARCHAR(120),
    bill_date DATE,
    due_date DATE,
    description text,
    gross_amount NUMERIC(14,2) NOT NULL,
    gst_percent NUMERIC(5,2),
    gst_amount NUMERIC(14,2),
    tds_section VARCHAR(20),
    tds_amount NUMERIC(14,2),
    net_payable NUMERIC(14,2) NOT NULL,
    paid_amount NUMERIC(14,2),
    balance_due NUMERIC(14,2),
    status VARCHAR(20) NOT NULL,
    approved_by_name VARCHAR(100),
    approved_date DATE,
    approval_notes text,
    payment_method VARCHAR(40),
    utr_reference VARCHAR(60),
    paid_date DATE,
    gl_voucher_number VARCHAR(30),
    created_by_name VARCHAR(100),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS finance_vendor_payments (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(24),
    payment_type VARCHAR(16) NOT NULL,
    vendor_id BIGINT,
    vendor_name VARCHAR(160),
    payment_date DATE NOT NULL,
    amount NUMERIC(14,2),
    payment_mode VARCHAR(40),
    paid_from VARCHAR(120),
    reference VARCHAR(120),
    status VARCHAR(30),
    notes text,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS finops.delivery_routing_events (
    alert_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    resident_id VARCHAR(100) NOT NULL,
    visitor_type VARCHAR(50) NOT NULL,
    sla_ms INTEGER NOT NULL,
    selected_initial_channel VARCHAR(30) NOT NULL,
    current_channel VARCHAR(30) NOT NULL,
    winning_channel VARCHAR(30),
    resolved_latency_ms INTEGER,
    sla_met BOOLEAN,
    total_cost_paise INTEGER NOT NULL,
    baseline_ivr_cost_paise INTEGER NOT NULL,
    savings_paise INTEGER NOT NULL,
    status VARCHAR(30) NOT NULL,
    routing_reason VARCHAR(400),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    resolved_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS finops.media_compression_audit (
    audit_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    asset_class VARCHAR(50) NOT NULL,
    original_bytes BIGINT NOT NULL,
    compressed_bytes BIGINT NOT NULL,
    format VARCHAR(20) NOT NULL,
    storage_tier VARCHAR(40) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS finops.resident_channel_profiles (
    resident_id VARCHAR(100) PRIMARY KEY,
    society_id BIGINT NOT NULL,
    ws_last_seen_at TIMESTAMP WITH TIME ZONE,
    fcm_p50_ms INTEGER NOT NULL,
    fcm_p90_ms INTEGER NOT NULL,
    fcm_ack_rate_7d DOUBLE PRECISION NOT NULL,
    wa_p50_ms INTEGER NOT NULL,
    wa_ack_rate_7d DOUBLE PRECISION NOT NULL,
    wa_opt_in BOOLEAN NOT NULL,
    ivr_ack_rate_7d DOUBLE PRECISION NOT NULL,
    oem_aggressive_doze BOOLEAN NOT NULL,
    preferred_channel VARCHAR(30) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS finops.storage_tier_policies (
    asset_class VARCHAR(50) PRIMARY KEY,
    target_format VARCHAR(20) NOT NULL,
    hot_tier VARCHAR(40) NOT NULL,
    hot_days INTEGER NOT NULL,
    warm_tier VARCHAR(40) NOT NULL,
    warm_days INTEGER NOT NULL,
    archive_tier VARCHAR(40) NOT NULL,
    retention_days INTEGER NOT NULL,
    min_billable_kb INTEGER NOT NULL,
    notes TEXT
);

CREATE TABLE IF NOT EXISTS food_ai_demand_predictions (
    id BIGSERIAL PRIMARY KEY,
    provider_type VARCHAR(50),
    provider_id BIGINT,
    prediction_date DATE,
    predicted_orders INTEGER,
    predicted_revenue NUMERIC(10,2),
    confidence NUMERIC(5,2),
    factors TEXT,
    generated_at TIMESTAMP,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_ai_grocery_lists (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    generated_for_date DATE,
    items TEXT,
    estimated_cost NUMERIC(10,2),
    status VARCHAR(20) NOT NULL,
    generated_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_ai_meal_plans (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    week_start DATE,
    meals TEXT,
    total_calories INTEGER,
    total_cost NUMERIC(10,2),
    generated_at TIMESTAMP,
    status VARCHAR(20) NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_ai_recommendations (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    recommendation_type VARCHAR(30) NOT NULL,
    title VARCHAR(200),
    description TEXT,
    data TEXT,
    score NUMERIC(5,2),
    status VARCHAR(20) NOT NULL,
    generated_at TIMESTAMP,
    expires_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_analytics_consumption_trends (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    month DATE,
    total_orders INTEGER,
    total_revenue NUMERIC(15,2),
    avg_order_value NUMERIC(10,2),
    top_cuisines TEXT,
    top_restaurants TEXT,
    veg_pct NUMERIC(5,2),
    non_veg_pct NUMERIC(5,2),
    subscription_count INTEGER,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_analytics_daily (
    id BIGSERIAL PRIMARY KEY,
    entity_type VARCHAR(100),
    entity_id BIGINT,
    date DATE,
    metric_name VARCHAR(200),
    metric_value NUMERIC(15,4),
    dimensions TEXT,
    community_id BIGINT,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_analytics_food_waste (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    month DATE,
    total_waste_kg NUMERIC(10,2),
    waste_by_source TEXT,
    cost_impact NUMERIC(10,2),
    reduction_pct NUMERIC(5,2),
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_calorie_logs (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    date DATE NOT NULL,
    meal_type VARCHAR(50),
    item_name VARCHAR(200),
    calories INTEGER,
    protein NUMERIC(10,2),
    carbs NUMERIC(10,2),
    fat NUMERIC(10,2),
    fiber NUMERIC(10,2),
    quantity NUMERIC(10,2),
    unit VARCHAR(50),
    source VARCHAR(20),
    reference_id BIGINT,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_caterers (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    cuisine_types TEXT,
    min_order_count INTEGER,
    max_order_count INTEGER,
    price_per_plate_from NUMERIC(10,2),
    price_per_plate_to NUMERIC(10,2),
    fssai_license VARCHAR(50),
    rating NUMERIC(3,2),
    total_events INTEGER,
    status VARCHAR(20) NOT NULL,
    logo_url VARCHAR(500),
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_catering_orders (
    id BIGSERIAL PRIMARY KEY,
    request_id BIGINT NOT NULL,
    caterer_id BIGINT NOT NULL,
    quotation_id BIGINT,
    order_number VARCHAR(50),
    total_amount NUMERIC(10,2),
    advance_amount NUMERIC(10,2),
    balance_amount NUMERIC(10,2),
    status VARCHAR(20) NOT NULL,
    payment_status VARCHAR(50),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_catering_packages (
    id BIGSERIAL PRIMARY KEY,
    caterer_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(500),
    occasion_type VARCHAR(30),
    items_per_plate INTEGER,
    price_per_plate NUMERIC(10,2),
    min_plates INTEGER,
    includes TEXT,
    image_url VARCHAR(500),
    active BOOLEAN,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_catering_quotations (
    id BIGSERIAL PRIMARY KEY,
    request_id BIGINT NOT NULL,
    caterer_id BIGINT NOT NULL,
    menu TEXT,
    price_per_plate NUMERIC(10,2),
    total_amount NUMERIC(10,2),
    valid_until DATE,
    status VARCHAR(20) NOT NULL,
    notes TEXT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_catering_requests (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    occasion_type VARCHAR(100),
    event_date DATE,
    event_time TIME,
    venue VARCHAR(500),
    guest_count INTEGER,
    budget NUMERIC(10,2),
    menu_preferences TEXT,
    dietary_requirements TEXT,
    status VARCHAR(20) NOT NULL,
    selected_caterer_id BIGINT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_catering_reviews (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rating INTEGER,
    food_rating INTEGER,
    service_rating INTEGER,
    presentation_rating INTEGER,
    review_text TEXT,
    images TEXT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_cloud_kitchens (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),
    address VARCHAR(500),
    latitude NUMERIC(10,7),
    longitude NUMERIC(10,7),
    owner_id BIGINT NOT NULL,
    capacity INTEGER,
    status VARCHAR(20) NOT NULL,
    license_number VARCHAR(100),
    kitchen_type VARCHAR(20) NOT NULL,
    rent NUMERIC(10,2),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_cloud_kitchen_analytics (
    id BIGSERIAL PRIMARY KEY,
    kitchen_id BIGINT NOT NULL,
    date DATE NOT NULL,
    total_orders INTEGER,
    revenue NUMERIC(12,2),
    utilization_pct NUMERIC(5,2),
    wastage_pct NUMERIC(5,2),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_cloud_kitchen_brands (
    id BIGSERIAL PRIMARY KEY,
    kitchen_id BIGINT NOT NULL,
    brand_name VARCHAR(200) NOT NULL,
    slug VARCHAR(200),
    description VARCHAR(1000),
    logo_url VARCHAR(500),
    cuisine_type VARCHAR(100),
    status VARCHAR(20) NOT NULL,
    rating NUMERIC(3,2),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_cloud_kitchen_equipment (
    id BIGSERIAL PRIMARY KEY,
    kitchen_id BIGINT NOT NULL,
    equipment_name VARCHAR(200) NOT NULL,
    quantity INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    last_maintenance DATE,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_cloud_kitchen_productions (
    id BIGSERIAL PRIMARY KEY,
    kitchen_id BIGINT NOT NULL,
    brand_id BIGINT,
    date DATE NOT NULL,
    item_id BIGINT,
    planned_quantity INTEGER,
    actual_quantity INTEGER,
    wastage INTEGER,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_cloud_kitchen_slots (
    id BIGSERIAL PRIMARY KEY,
    kitchen_id BIGINT NOT NULL,
    brand_id BIGINT,
    day_of_week INTEGER NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_community_kitchens (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    kitchen_type VARCHAR(30) NOT NULL,
    location VARCHAR(500),
    description VARCHAR(1000),
    capacity INTEGER,
    manager_id BIGINT,
    status VARCHAR(20) NOT NULL,
    opening_time TIME,
    closing_time TIME,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_community_kitchen_bookings (
    id BIGSERIAL PRIMARY KEY,
    menu_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    quantity INTEGER NOT NULL,
    total_amount NUMERIC(10,2) NOT NULL,
    status VARCHAR(20) NOT NULL,
    pickup_code VARCHAR(20),
    pickup_time TIMESTAMP,
    picked_up_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_community_kitchen_feedback (
    id BIGSERIAL PRIMARY KEY,
    kitchen_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    date DATE NOT NULL,
    meal_type VARCHAR(20),
    rating INTEGER NOT NULL,
    comments TEXT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_community_kitchen_menus (
    id BIGSERIAL PRIMARY KEY,
    kitchen_id BIGINT NOT NULL,
    date DATE NOT NULL,
    meal_type VARCHAR(20) NOT NULL,
    items TEXT,
    price_per_plate NUMERIC(10,2),
    total_plates INTEGER,
    booked_plates INTEGER NOT NULL,
    cutoff_time TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_community_kitchen_staff (
    id BIGSERIAL PRIMARY KEY,
    kitchen_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(100),
    shift VARCHAR(50),
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_community_kitchen_tokens (
    id BIGSERIAL PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    token_number VARCHAR(50) NOT NULL,
    qr_code VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    used_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_community_kitchen_waste (
    id BIGSERIAL PRIMARY KEY,
    kitchen_id BIGINT NOT NULL,
    date DATE NOT NULL,
    meal_type VARCHAR(20),
    food_prepared_kg NUMERIC(10,2),
    food_consumed_kg NUMERIC(10,2),
    waste_kg NUMERIC(10,2),
    waste_type VARCHAR(100),
    disposal_method VARCHAR(100),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_corporate_accounts (
    id BIGSERIAL PRIMARY KEY,
    company_name VARCHAR(200) NOT NULL,
    billing_address TEXT,
    contact_person VARCHAR(200),
    contact_email VARCHAR(200),
    contact_phone VARCHAR(20),
    gst_number VARCHAR(30),
    credit_limit NUMERIC(10,2),
    balance NUMERIC(10,2),
    status VARCHAR(20),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_corporate_cafeterias (
    id BIGSERIAL PRIMARY KEY,
    account_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    location VARCHAR(500),
    capacity INTEGER,
    manager_id BIGINT,
    status VARCHAR(20) NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_corporate_cafeteria_menus (
    id BIGSERIAL PRIMARY KEY,
    cafeteria_id BIGINT NOT NULL,
    date DATE NOT NULL,
    meal_type VARCHAR(50),
    items TEXT,
    price NUMERIC(10,2),
    total_plates INTEGER,
    booked_plates INTEGER,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_corporate_catering_requests (
    id BIGSERIAL PRIMARY KEY,
    account_id BIGINT NOT NULL,
    requested_by_id BIGINT NOT NULL,
    event_name VARCHAR(200),
    event_date DATE,
    event_time TIME,
    guest_count INTEGER,
    budget NUMERIC(10,2),
    menu_preferences TEXT,
    dietary_requirements TEXT,
    venue VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    notes TEXT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_corporate_meal_cards (
    id BIGSERIAL PRIMARY KEY,
    account_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    card_number VARCHAR(50),
    daily_limit NUMERIC(10,2),
    monthly_limit NUMERIC(10,2),
    balance NUMERIC(10,2),
    status VARCHAR(20),
    valid_from DATE,
    valid_until DATE,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_corporate_meal_card_transactions (
    id BIGSERIAL PRIMARY KEY,
    card_id BIGINT NOT NULL,
    order_id BIGINT,
    amount NUMERIC(10,2),
    transaction_type VARCHAR(20),
    balance_after NUMERIC(10,2),
    description VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_delivery_assignments (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    partner_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    assigned_at TIMESTAMP,
    accepted_at TIMESTAMP,
    picked_up_at TIMESTAMP,
    delivered_at TIMESTAMP,
    distance_km NUMERIC(10,2),
    delivery_fee NUMERIC(10,2),
    tip NUMERIC(10,2),
    otp_code VARCHAR(6),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_delivery_lockers (
    id BIGSERIAL PRIMARY KEY,
    location_name VARCHAR(200) NOT NULL,
    locker_code VARCHAR(50),
    capacity INTEGER,
    available INTEGER,
    temperature_controlled BOOLEAN NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_delivery_locker_assignments (
    id BIGSERIAL PRIMARY KEY,
    locker_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    compartment_number VARCHAR(20),
    access_code VARCHAR(20),
    assigned_at TIMESTAMP,
    picked_up_at TIMESTAMP,
    expires_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_delivery_partners (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    vehicle_type VARCHAR(20) NOT NULL,
    vehicle_number VARCHAR(20),
    license_number VARCHAR(50),
    status VARCHAR(20) NOT NULL,
    current_latitude NUMERIC(10,7),
    current_longitude NUMERIC(10,7),
    rating NUMERIC(3,2),
    total_deliveries INTEGER,
    active_zone VARCHAR(100),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_delivery_route_logs (
    id BIGSERIAL PRIMARY KEY,
    assignment_id BIGINT NOT NULL,
    latitude NUMERIC(10,7),
    longitude NUMERIC(10,7),
    speed NUMERIC(5,2),
    timestamp TIMESTAMP NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_delivery_zones (
    id BIGSERIAL PRIMARY KEY,
    zone_name VARCHAR(200) NOT NULL,
    zone_type VARCHAR(20) NOT NULL,
    polygon TEXT,
    base_delivery_fee NUMERIC(10,2),
    per_km_fee NUMERIC(10,2),
    surge_multiplier NUMERIC(5,2),
    active BOOLEAN NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_dining_events (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    venue VARCHAR(500),
    event_type VARCHAR(20) NOT NULL,
    date DATE NOT NULL,
    time TIME NOT NULL,
    capacity INTEGER,
    booked INTEGER,
    price NUMERIC(10,2),
    menu TEXT,
    image_url VARCHAR(500),
    organizer_id BIGINT,
    status VARCHAR(20) NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_dining_feedbacks (
    id BIGSERIAL PRIMARY KEY,
    reservation_id BIGINT,
    user_id BIGINT NOT NULL,
    overall_rating INTEGER,
    food_rating INTEGER,
    service_rating INTEGER,
    ambiance_rating INTEGER,
    comments TEXT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_dining_pre_orders (
    id BIGSERIAL PRIMARY KEY,
    reservation_id BIGINT,
    items TEXT,
    total_amount NUMERIC(10,2),
    status VARCHAR(20) NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_dining_reservations (
    id BIGSERIAL PRIMARY KEY,
    restaurant_id BIGINT,
    user_id BIGINT NOT NULL,
    reservation_type VARCHAR(20) NOT NULL,
    date DATE NOT NULL,
    time TIME NOT NULL,
    party_size INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    table_id BIGINT,
    special_requests TEXT,
    occasion VARCHAR(200),
    pre_order_id BIGINT,
    confirmation_code VARCHAR(50),
    checked_in_at TIMESTAMP,
    checked_out_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_dining_waitlists (
    id BIGSERIAL PRIMARY KEY,
    restaurant_id BIGINT,
    user_id BIGINT NOT NULL,
    party_size INTEGER NOT NULL,
    estimated_wait INTEGER,
    status VARCHAR(20) NOT NULL,
    joined_at TIMESTAMP,
    notified_at TIMESTAMP,
    seated_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_events (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    event_type VARCHAR(30),
    venue VARCHAR(500),
    date DATE,
    start_time TIME,
    end_time TIME,
    capacity INTEGER,
    registered INTEGER,
    price NUMERIC(10,2),
    image_url VARCHAR(500),
    organizer_id BIGINT,
    status VARCHAR(20),
    registration_deadline TIMESTAMP,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_event_contributions (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    item_name VARCHAR(200),
    item_type VARCHAR(20),
    quantity VARCHAR(100),
    serving_size VARCHAR(100),
    is_veg BOOLEAN,
    allergens TEXT,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_event_feedbacks (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rating INTEGER,
    food_rating INTEGER,
    organization_rating INTEGER,
    venue_rating INTEGER,
    comments TEXT,
    suggestions TEXT,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_event_registrations (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    guests INTEGER,
    total_amount NUMERIC(10,2),
    status VARCHAR(20),
    qr_code VARCHAR(200),
    checked_in_at TIMESTAMP,
    dietary_requirements TEXT,
    contribution_item VARCHAR(200),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_event_sponsors (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    sponsor_name VARCHAR(200),
    logo_url VARCHAR(500),
    contribution_type VARCHAR(100),
    amount NUMERIC(10,2),
    active BOOLEAN,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_grocery_categories (
    id BIGSERIAL PRIMARY KEY,
    store_id BIGINT,
    name VARCHAR(200) NOT NULL,
    slug VARCHAR(200),
    icon VARCHAR(100),
    parent_id BIGINT,
    sort_order INTEGER,
    active BOOLEAN,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_grocery_delivery_slots (
    id BIGSERIAL PRIMARY KEY,
    store_id BIGINT NOT NULL,
    date DATE NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    capacity INTEGER,
    booked INTEGER,
    slot_type VARCHAR(20),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_grocery_orders (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    store_id BIGINT NOT NULL,
    order_number VARCHAR(50),
    status VARCHAR(20) NOT NULL,
    subtotal NUMERIC(10,2),
    tax NUMERIC(10,2),
    delivery_fee NUMERIC(10,2),
    discount NUMERIC(10,2),
    total_amount NUMERIC(10,2),
    delivery_address TEXT,
    delivery_slot TIMESTAMP,
    delivered_at TIMESTAMP,
    payment_status VARCHAR(20),
    payment_method VARCHAR(50),
    payment_order_id BIGINT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_grocery_order_items (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    product_name VARCHAR(200),
    quantity INTEGER,
    unit_price NUMERIC(10,2),
    total_price NUMERIC(10,2),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_grocery_products (
    id BIGSERIAL PRIMARY KEY,
    store_id BIGINT NOT NULL,
    vendor_variant_id BIGINT,
    category_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    slug VARCHAR(200),
    description VARCHAR(2000),
    image_url VARCHAR(500),
    images TEXT,
    brand VARCHAR(200),
    unit VARCHAR(50),
    unit_value NUMERIC(10,2),
    price NUMERIC(10,2),
    discounted_price NUMERIC(10,2),
    stock INTEGER,
    low_stock_threshold INTEGER,
    barcode VARCHAR(100),
    is_organic BOOLEAN NOT NULL,
    is_featured BOOLEAN NOT NULL,
    nutritional_info TEXT,
    active BOOLEAN,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_grocery_stores (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    slug VARCHAR(200),
    description VARCHAR(2000),
    address VARCHAR(500),
    logo_url VARCHAR(500),
    cover_image_url VARCHAR(500),
    store_type VARCHAR(20),
    status VARCHAR(20) NOT NULL,
    rating NUMERIC(3,2),
    delivery_enabled BOOLEAN NOT NULL,
    min_order NUMERIC(10,2),
    delivery_fee NUMERIC(10,2),
    owner_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_grocery_wishlists (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    added_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_group_orders (
    id BIGSERIAL PRIMARY KEY,
    created_by BIGINT NOT NULL,
    title VARCHAR(200),
    status VARCHAR(20),
    provider_type VARCHAR(50),
    provider_id BIGINT,
    join_code VARCHAR(20),
    expires_at TIMESTAMP,
    max_participants INTEGER,
    split_type VARCHAR(20),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_group_order_participants (
    id BIGSERIAL PRIMARY KEY,
    group_order_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    individual_total NUMERIC(10,2),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_home_chefs (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    kitchen_name VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    speciality VARCHAR(200),
    cuisine_types TEXT,
    fssai_license VARCHAR(50),
    status VARCHAR(20) NOT NULL,
    verification_status VARCHAR(50),
    max_orders_per_day INTEGER,
    rating NUMERIC(3,2),
    total_ratings INTEGER,
    total_orders INTEGER,
    revenue_total NUMERIC(12,2),
    commission_rate NUMERIC(5,2),
    profile_image_url VARCHAR(500),
    cover_image_url VARCHAR(500),
    availability_status VARCHAR(20),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_home_chef_certifications (
    id BIGSERIAL PRIMARY KEY,
    chef_id BIGINT NOT NULL,
    certification_name VARCHAR(200) NOT NULL,
    issuing_authority VARCHAR(200),
    certificate_url VARCHAR(500),
    valid_until DATE,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_home_chef_galleries (
    id BIGSERIAL PRIMARY KEY,
    chef_id BIGINT NOT NULL,
    image_url VARCHAR(500) NOT NULL,
    caption VARCHAR(300),
    sort_order INTEGER,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_home_chef_menus (
    id BIGSERIAL PRIMARY KEY,
    chef_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),
    image_url VARCHAR(500),
    price NUMERIC(10,2) NOT NULL,
    category VARCHAR(100),
    is_veg BOOLEAN,
    calories INTEGER,
    protein NUMERIC(10,2),
    preparation_time INTEGER,
    available_days TEXT,
    order_before_time TIME,
    max_quantity INTEGER,
    sort_order INTEGER,
    active BOOLEAN NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_home_chef_operating_hours (
    id BIGSERIAL PRIMARY KEY,
    chef_id BIGINT NOT NULL,
    day_of_week INTEGER NOT NULL,
    available BOOLEAN NOT NULL,
    start_time TIME,
    end_time TIME,
    max_orders INTEGER,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_home_chef_payouts (
    id BIGSERIAL PRIMARY KEY,
    chef_id BIGINT NOT NULL,
    amount NUMERIC(12,2) NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    transaction_ref VARCHAR(200),
    paid_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_home_chef_reviews (
    id BIGSERIAL PRIMARY KEY,
    chef_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    order_id BIGINT,
    rating INTEGER NOT NULL,
    review_text TEXT,
    taste_rating INTEGER,
    hygiene_rating INTEGER,
    packaging_rating INTEGER,
    value_rating INTEGER,
    images TEXT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_home_chef_specialties (
    id BIGSERIAL PRIMARY KEY,
    chef_id BIGINT NOT NULL,
    specialty_name VARCHAR(200) NOT NULL,
    description VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_kitchen_inventories (
    id BIGSERIAL PRIMARY KEY,
    kitchen_type VARCHAR(30),
    kitchen_id BIGINT,
    item_name VARCHAR(200) NOT NULL,
    category VARCHAR(100),
    unit VARCHAR(50),
    current_stock NUMERIC(10,2),
    min_stock NUMERIC(10,2),
    max_stock NUMERIC(10,2),
    reorder_level NUMERIC(10,2),
    unit_cost NUMERIC(10,2),
    last_restocked_at TIMESTAMP,
    expiry_date DATE,
    storage_location VARCHAR(200),
    barcode VARCHAR(100),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_kitchen_inventory_forecasts (
    id BIGSERIAL PRIMARY KEY,
    kitchen_type VARCHAR(50),
    kitchen_id BIGINT,
    item_name VARCHAR(200),
    forecast_date DATE,
    predicted_demand NUMERIC(10,2),
    confidence NUMERIC(5,2),
    generated_at TIMESTAMP,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_kitchen_inventory_transactions (
    id BIGSERIAL PRIMARY KEY,
    inventory_id BIGINT NOT NULL,
    transaction_type VARCHAR(20),
    quantity NUMERIC(10,2),
    unit_cost NUMERIC(10,2),
    reference_type VARCHAR(50),
    reference_id BIGINT,
    notes VARCHAR(500),
    performed_by_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_kitchen_purchase_orders (
    id BIGSERIAL PRIMARY KEY,
    kitchen_type VARCHAR(50),
    kitchen_id BIGINT,
    supplier_id BIGINT NOT NULL,
    order_number VARCHAR(50),
    status VARCHAR(20) NOT NULL,
    total_amount NUMERIC(10,2),
    expected_delivery DATE,
    approved_by_id BIGINT,
    notes VARCHAR(500),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_kitchen_purchase_order_items (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    inventory_id BIGINT NOT NULL,
    quantity NUMERIC(10,2),
    unit_cost NUMERIC(10,2),
    received_quantity NUMERIC(10,2),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_kitchen_suppliers (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    contact_person VARCHAR(200),
    email VARCHAR(200),
    phone VARCHAR(20),
    address TEXT,
    gst_number VARCHAR(30),
    rating NUMERIC(3,2),
    payment_terms VARCHAR(200),
    active BOOLEAN,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_kitchen_waste_logs (
    id BIGSERIAL PRIMARY KEY,
    kitchen_type VARCHAR(50),
    kitchen_id BIGINT,
    date DATE,
    item_name VARCHAR(200),
    quantity NUMERIC(10,2),
    unit VARCHAR(50),
    reason VARCHAR(30),
    cost_impact NUMERIC(10,2),
    logged_by_id BIGINT,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_loyalty_coupons (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(50),
    title VARCHAR(200),
    description VARCHAR(500),
    discount_type VARCHAR(20),
    discount_value NUMERIC(10,2),
    min_order NUMERIC(10,2),
    max_discount NUMERIC(10,2),
    valid_from TIMESTAMP,
    valid_until TIMESTAMP,
    usage_limit INTEGER,
    used_count INTEGER,
    applicable_to VARCHAR(20),
    provider_id BIGINT,
    active BOOLEAN,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_loyalty_coupon_usages (
    id BIGSERIAL PRIMARY KEY,
    coupon_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    order_id BIGINT,
    discount_applied NUMERIC(10,2),
    used_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_loyalty_gift_cards (
    id BIGSERIAL PRIMARY KEY,
    card_number VARCHAR(50),
    balance NUMERIC(10,2),
    original_amount NUMERIC(10,2),
    purchased_by_id BIGINT NOT NULL,
    gifted_to_id BIGINT,
    status VARCHAR(20),
    valid_until DATE,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_loyalty_members (
    id BIGSERIAL PRIMARY KEY,
    program_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    points_balance INTEGER,
    lifetime_points INTEGER,
    tier VARCHAR(20),
    joined_at TIMESTAMP,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_loyalty_programs (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(500),
    program_type VARCHAR(20),
    points_per_rupee NUMERIC(10,2),
    min_redeem_points INTEGER,
    point_value NUMERIC(10,4),
    status VARCHAR(20),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_loyalty_transactions (
    id BIGSERIAL PRIMARY KEY,
    member_id BIGINT NOT NULL,
    transaction_type VARCHAR(20),
    points INTEGER,
    reference_type VARCHAR(50),
    reference_id BIGINT,
    description VARCHAR(500),
    expires_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_meal_plans (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    nutritionist_id BIGINT,
    name VARCHAR(200),
    description VARCHAR(500),
    start_date DATE,
    end_date DATE,
    goal VARCHAR(200),
    daily_calories INTEGER,
    daily_protein NUMERIC(10,2),
    status VARCHAR(20),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_meal_plan_items (
    id BIGSERIAL PRIMARY KEY,
    plan_id BIGINT NOT NULL,
    day_of_week INTEGER,
    meal_type VARCHAR(50),
    recipe_id BIGINT,
    item_name VARCHAR(200),
    calories INTEGER,
    protein NUMERIC(10,2),
    carbs NUMERIC(10,2),
    fat NUMERIC(10,2),
    portion_size VARCHAR(100),
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_menu_categories (
    id BIGSERIAL PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    slug VARCHAR(200),
    description VARCHAR(500),
    image_url VARCHAR(500),
    sort_order INTEGER,
    active BOOLEAN NOT NULL,
    parent_id BIGINT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_menu_combo_items (
    id BIGSERIAL PRIMARY KEY,
    combo_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    quantity INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_menu_items (
    id BIGSERIAL PRIMARY KEY,
    category_id BIGINT NOT NULL,
    restaurant_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    slug VARCHAR(200),
    description VARCHAR(1000),
    image_url VARCHAR(500),
    price NUMERIC(10,2) NOT NULL,
    discounted_price NUMERIC(10,2),
    is_veg BOOLEAN,
    is_vegan BOOLEAN,
    is_jain BOOLEAN,
    spice_level INTEGER,
    calories INTEGER,
    protein NUMERIC(10,2),
    carbs NUMERIC(10,2),
    fat NUMERIC(10,2),
    fiber NUMERIC(10,2),
    preparation_time INTEGER,
    is_available BOOLEAN NOT NULL,
    is_featured BOOLEAN,
    is_bestseller BOOLEAN,
    sort_order INTEGER,
    tags TEXT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_menu_item_addons (
    id BIGSERIAL PRIMARY KEY,
    item_id BIGINT NOT NULL,
    addon_group_name VARCHAR(200) NOT NULL,
    addon_name VARCHAR(200) NOT NULL,
    price NUMERIC(10,2) NOT NULL,
    is_default BOOLEAN NOT NULL,
    max_quantity INTEGER,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_menu_item_combos (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    restaurant_id BIGINT NOT NULL,
    description VARCHAR(1000),
    image_url VARCHAR(500),
    combo_price NUMERIC(10,2) NOT NULL,
    original_price NUMERIC(10,2),
    active BOOLEAN NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_menu_item_variants (
    id BIGSERIAL PRIMARY KEY,
    item_id BIGINT NOT NULL,
    variant_name VARCHAR(200) NOT NULL,
    price NUMERIC(10,2) NOT NULL,
    is_default BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_notification_logs (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT,
    notification_type VARCHAR(100),
    channel VARCHAR(20),
    title VARCHAR(200),
    message TEXT,
    reference_type VARCHAR(50),
    reference_id BIGINT,
    status VARCHAR(20),
    sent_at TIMESTAMP,
    community_id BIGINT,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_notification_preferences (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT,
    order_updates BOOLEAN,
    promotions BOOLEAN,
    subscription_reminders BOOLEAN,
    expiry_alerts BOOLEAN,
    event_notifications BOOLEAN,
    nutrition_reminders BOOLEAN,
    delivery_updates BOOLEAN,
    community_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_nutrition_consultations (
    id BIGSERIAL PRIMARY KEY,
    nutritionist_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    scheduled_at TIMESTAMP,
    duration_minutes INTEGER,
    status VARCHAR(20),
    consultation_type VARCHAR(20),
    notes TEXT,
    follow_up_date DATE,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_nutritionists (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    qualification VARCHAR(200),
    specialization VARCHAR(200),
    license_number VARCHAR(50),
    experience_years INTEGER,
    bio TEXT,
    consultation_fee NUMERIC(10,2),
    rating NUMERIC(3,2),
    status VARCHAR(20),
    profile_image_url VARCHAR(500),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_orders (
    id BIGSERIAL PRIMARY KEY,
    order_number VARCHAR(50),
    user_id BIGINT NOT NULL,
    provider_type VARCHAR(30),
    provider_id BIGINT,
    order_type VARCHAR(20),
    status VARCHAR(30),
    subtotal NUMERIC(10,2),
    tax NUMERIC(10,2),
    delivery_fee NUMERIC(10,2),
    discount NUMERIC(10,2),
    total_amount NUMERIC(10,2),
    payment_status VARCHAR(20),
    payment_method VARCHAR(50),
    payment_order_id BIGINT,
    delivery_address TEXT,
    delivery_latitude NUMERIC(10,7),
    delivery_longitude NUMERIC(10,7),
    delivery_instructions VARCHAR(500),
    estimated_delivery TIMESTAMP,
    actual_delivery TIMESTAMP,
    placed_at TIMESTAMP,
    confirmed_at TIMESTAMP,
    preparing_at TIMESTAMP,
    ready_at TIMESTAMP,
    delivered_at TIMESTAMP,
    cancelled_at TIMESTAMP,
    cancellation_reason VARCHAR(500),
    is_group_order BOOLEAN,
    group_order_id BIGINT,
    scheduled_for TIMESTAMP,
    is_gift BOOLEAN,
    gift_message VARCHAR(500),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_order_items (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    item_id BIGINT,
    item_name VARCHAR(200),
    quantity INTEGER,
    unit_price NUMERIC(10,2),
    total_price NUMERIC(10,2),
    variant_name VARCHAR(200),
    special_instructions VARCHAR(500),
    is_veg BOOLEAN,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_order_item_addons (
    id BIGSERIAL PRIMARY KEY,
    order_item_id BIGINT NOT NULL,
    addon_name VARCHAR(200),
    price NUMERIC(10,2),
    quantity INTEGER,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_order_ratings (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    overall_rating INTEGER,
    food_rating INTEGER,
    delivery_rating INTEGER,
    packaging_rating INTEGER,
    review_text TEXT,
    images TEXT,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_order_refunds (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    amount NUMERIC(10,2) NOT NULL,
    reason VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    processed_by_id BIGINT,
    processed_at TIMESTAMP,
    refund_method VARCHAR(50),
    transaction_ref VARCHAR(200),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_order_tracking (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    status VARCHAR(50),
    latitude NUMERIC(10,7),
    longitude NUMERIC(10,7),
    notes VARCHAR(500),
    timestamp TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_pantry_alerts (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    pantry_item_id BIGINT NOT NULL,
    alert_type VARCHAR(20),
    message VARCHAR(500),
    is_read BOOLEAN,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_pantry_consumption_logs (
    id BIGSERIAL PRIMARY KEY,
    pantry_item_id BIGINT NOT NULL,
    quantity_used NUMERIC(10,2),
    used_for VARCHAR(200),
    logged_at TIMESTAMP,
    user_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_pantry_items (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    item_name VARCHAR(200) NOT NULL,
    category VARCHAR(100),
    quantity NUMERIC(10,2),
    unit VARCHAR(50),
    purchase_date DATE,
    expiry_date DATE,
    barcode VARCHAR(100),
    image_url VARCHAR(500),
    storage_location VARCHAR(20),
    status VARCHAR(20),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_pantry_shopping_lists (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    name VARCHAR(200),
    status VARCHAR(20),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_pantry_shopping_list_items (
    id BIGSERIAL PRIMARY KEY,
    list_id BIGINT NOT NULL,
    item_name VARCHAR(200),
    category VARCHAR(100),
    quantity NUMERIC(10,2),
    unit VARCHAR(50),
    estimated_price NUMERIC(10,2),
    is_purchased BOOLEAN,
    purchased_price NUMERIC(10,2),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_payments (
    id BIGSERIAL PRIMARY KEY,
    order_type VARCHAR(30),
    order_id BIGINT,
    user_id BIGINT,
    amount NUMERIC(10,2),
    payment_method VARCHAR(30),
    payment_gateway VARCHAR(100),
    transaction_id VARCHAR(200),
    status VARCHAR(20),
    gateway_response TEXT,
    community_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_recipes (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    slug VARCHAR(200),
    description VARCHAR(2000),
    cuisine_type VARCHAR(100),
    meal_type VARCHAR(100),
    course_type VARCHAR(30),
    difficulty VARCHAR(20),
    prep_time INTEGER,
    cook_time INTEGER,
    total_time INTEGER,
    servings INTEGER,
    calories INTEGER,
    protein NUMERIC(10,2),
    carbs NUMERIC(10,2),
    fat NUMERIC(10,2),
    image_url VARCHAR(500),
    video_url VARCHAR(500),
    instructions TEXT,
    tips TEXT,
    tags TEXT,
    is_veg BOOLEAN,
    is_vegan BOOLEAN,
    is_gluten_free BOOLEAN,
    author_id BIGINT,
    source_type VARCHAR(20),
    status VARCHAR(20),
    view_count INTEGER,
    like_count INTEGER,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_recipe_collections (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(500),
    image_url VARCHAR(500),
    user_id BIGINT,
    is_public BOOLEAN,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_recipe_collection_items (
    id BIGSERIAL PRIMARY KEY,
    collection_id BIGINT NOT NULL,
    recipe_id BIGINT NOT NULL,
    sort_order INTEGER,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_recipe_comments (
    id BIGSERIAL PRIMARY KEY,
    recipe_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    comment_text TEXT,
    parent_id BIGINT,
    likes INTEGER,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_recipe_ingredients (
    id BIGSERIAL PRIMARY KEY,
    recipe_id BIGINT NOT NULL,
    ingredient_name VARCHAR(200),
    quantity NUMERIC(10,2),
    unit VARCHAR(50),
    is_optional BOOLEAN,
    substitute VARCHAR(200),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_recipe_ratings (
    id BIGSERIAL PRIMARY KEY,
    recipe_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rating INTEGER,
    tried_it BOOLEAN,
    review_text TEXT,
    images TEXT,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_resident_allergies (
    id BIGSERIAL PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    allergy_name VARCHAR(200) NOT NULL,
    severity VARCHAR(20),
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_resident_cuisine_preferences (
    id BIGSERIAL PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    cuisine_name VARCHAR(100) NOT NULL,
    preference_level INTEGER,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_resident_family_members (
    id BIGSERIAL PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    relationship VARCHAR(100),
    age INTEGER,
    diet_type VARCHAR(30),
    allergies TEXT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_resident_favorites (
    id BIGSERIAL PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    favorite_type VARCHAR(20) NOT NULL,
    reference_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_resident_goals (
    id BIGSERIAL PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    goal_type VARCHAR(100) NOT NULL,
    target_value NUMERIC(10,2),
    current_value NUMERIC(10,2),
    unit VARCHAR(50),
    start_date DATE,
    target_date DATE,
    status VARCHAR(20),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_resident_meal_timings (
    id BIGSERIAL PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    meal_type VARCHAR(20) NOT NULL,
    preferred_time TIME,
    flexibility_minutes INTEGER,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_resident_medical_restrictions (
    id BIGSERIAL PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    restriction_name VARCHAR(200) NOT NULL,
    prescribed_by VARCHAR(200),
    valid_until DATE,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_resident_profiles (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    diet_type VARCHAR(30),
    calorie_goal INTEGER,
    protein_goal NUMERIC(10,2),
    weight_goal NUMERIC(10,2),
    health_goal VARCHAR(500),
    fitness_goal VARCHAR(500),
    water_intake_goal INTEGER,
    coffee_limit INTEGER,
    daily_nutrition_score NUMERIC(10,2),
    ai_lifestyle_score NUMERIC(10,2),
    bmi NUMERIC(10,2),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_restaurants (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    slug VARCHAR(200),
    description VARCHAR(2000),
    cuisine_types TEXT,
    address VARCHAR(500),
    latitude NUMERIC(10,7),
    longitude NUMERIC(10,7),
    phone VARCHAR(20),
    email VARCHAR(200),
    logo_url VARCHAR(500),
    cover_image_url VARCHAR(500),
    fssai_license VARCHAR(50),
    gst_number VARCHAR(30),
    status VARCHAR(20) NOT NULL,
    rating NUMERIC(3,2),
    total_ratings INTEGER,
    commission_rate NUMERIC(5,2),
    opening_time TIME,
    closing_time TIME,
    delivery_enabled BOOLEAN NOT NULL,
    takeaway_enabled BOOLEAN NOT NULL,
    dine_in_enabled BOOLEAN NOT NULL,
    min_order_amount NUMERIC(10,2),
    avg_delivery_time INTEGER,
    featured BOOLEAN NOT NULL,
    verified BOOLEAN NOT NULL,
    owner_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_restaurant_analytics (
    id BIGSERIAL PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    date DATE NOT NULL,
    total_orders INTEGER,
    total_revenue NUMERIC(12,2),
    avg_order_value NUMERIC(10,2),
    new_customers INTEGER,
    repeat_customers INTEGER,
    avg_preparation_time INTEGER,
    avg_delivery_time INTEGER,
    cancellation_rate NUMERIC(5,2),
    rating_avg NUMERIC(3,2),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_restaurant_branches (
    id BIGSERIAL PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    branch_name VARCHAR(200) NOT NULL,
    address VARCHAR(500),
    latitude NUMERIC(10,7),
    longitude NUMERIC(10,7),
    phone VARCHAR(20),
    manager_id BIGINT,
    active BOOLEAN NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_restaurant_documents (
    id BIGSERIAL PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    document_type VARCHAR(100) NOT NULL,
    document_url VARCHAR(500) NOT NULL,
    verified BOOLEAN NOT NULL,
    verified_by BIGINT,
    verified_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_restaurant_offers (
    id BIGSERIAL PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(500),
    offer_type VARCHAR(20) NOT NULL,
    discount_value NUMERIC(10,2),
    min_order NUMERIC(10,2),
    max_discount NUMERIC(10,2),
    valid_from TIMESTAMP,
    valid_until TIMESTAMP,
    usage_limit INTEGER,
    used_count INTEGER NOT NULL,
    coupon_code VARCHAR(50),
    terms TEXT,
    active BOOLEAN NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_restaurant_operating_hours (
    id BIGSERIAL PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    day_of_week INTEGER NOT NULL,
    open_time TIME,
    close_time TIME,
    is_closed BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_restaurant_reviews (
    id BIGSERIAL PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rating INTEGER NOT NULL,
    title VARCHAR(200),
    review_text TEXT,
    food_rating INTEGER,
    service_rating INTEGER,
    ambiance_rating INTEGER,
    value_rating INTEGER,
    images TEXT,
    helpful_count INTEGER NOT NULL,
    reported BOOLEAN NOT NULL,
    reply_text TEXT,
    reply_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_restaurant_staff (
    id BIGSERIAL PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    joined_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_restaurant_tables (
    id BIGSERIAL PRIMARY KEY,
    restaurant_id BIGINT NOT NULL,
    table_number VARCHAR(20) NOT NULL,
    capacity INTEGER NOT NULL,
    location VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    qr_code VARCHAR(500),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_reviews (
    id BIGSERIAL PRIMARY KEY,
    entity_type VARCHAR(30),
    entity_id BIGINT,
    user_id BIGINT,
    rating INTEGER,
    title VARCHAR(200),
    review_text TEXT,
    images TEXT,
    helpful_count INTEGER,
    reported BOOLEAN,
    status VARCHAR(20),
    community_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_review_reports (
    id BIGSERIAL PRIMARY KEY,
    review_id BIGINT,
    reporter_id BIGINT,
    reason VARCHAR(500),
    status VARCHAR(20),
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_review_responses (
    id BIGSERIAL PRIMARY KEY,
    review_id BIGINT,
    responder_id BIGINT,
    response_text TEXT,
    responded_at TIMESTAMP,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_subscriptions (
    id BIGSERIAL PRIMARY KEY,
    plan_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    start_date DATE,
    end_date DATE,
    status VARCHAR(20),
    auto_renew BOOLEAN,
    delivery_address TEXT,
    delivery_instructions VARCHAR(500),
    payment_method VARCHAR(50),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_subscription_customizations (
    id BIGSERIAL PRIMARY KEY,
    subscription_id BIGINT NOT NULL,
    day_of_week INTEGER,
    meal_preference VARCHAR(200),
    exclude_ingredients TEXT,
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_subscription_deliveries (
    id BIGSERIAL PRIMARY KEY,
    subscription_id BIGINT NOT NULL,
    date DATE,
    meal_type VARCHAR(50),
    status VARCHAR(30),
    delivered_at TIMESTAMP,
    delivery_partner_id BIGINT,
    feedback_rating INTEGER,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_subscription_invoices (
    id BIGSERIAL PRIMARY KEY,
    subscription_id BIGINT NOT NULL,
    invoice_number VARCHAR(50),
    period_start DATE,
    period_end DATE,
    total_meals INTEGER,
    amount NUMERIC(10,2),
    tax NUMERIC(10,2),
    discount NUMERIC(10,2),
    final_amount NUMERIC(10,2),
    status VARCHAR(20),
    paid_at TIMESTAMP,
    payment_ref VARCHAR(200),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_subscription_pauses (
    id BIGSERIAL PRIMARY KEY,
    subscription_id BIGINT NOT NULL,
    pause_start DATE,
    pause_end DATE,
    reason VARCHAR(500),
    status VARCHAR(20),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_subscription_plans (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),
    plan_type VARCHAR(20),
    target_audience VARCHAR(20),
    provider_type VARCHAR(30),
    provider_id BIGINT,
    price_per_meal NUMERIC(10,2),
    monthly_price NUMERIC(10,2),
    min_days INTEGER,
    includes_weekends BOOLEAN,
    active BOOLEAN NOT NULL,
    image_url VARCHAR(500),
    nutrition_info TEXT,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_wallets (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT,
    balance NUMERIC(10,2),
    community_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_wallet_transactions (
    id BIGSERIAL PRIMARY KEY,
    wallet_id BIGINT,
    transaction_type VARCHAR(20),
    amount NUMERIC(10,2),
    reference_type VARCHAR(50),
    reference_id BIGINT,
    description VARCHAR(500),
    balance_after NUMERIC(10,2),
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_water_logs (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    date DATE NOT NULL,
    intake_ml INTEGER,
    goal_ml INTEGER,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_weight_logs (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    date DATE NOT NULL,
    weight NUMERIC(10,2),
    unit VARCHAR(10),
    body_fat_pct NUMERIC(5,2),
    muscle_mass NUMERIC(10,2),
    notes VARCHAR(500),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS food_workflow_definitions (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    entity_type VARCHAR(100),
    trigger_event VARCHAR(200),
    steps TEXT,
    active BOOLEAN,
    community_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS food_workflow_instances (
    id BIGSERIAL PRIMARY KEY,
    definition_id BIGINT,
    entity_type VARCHAR(100),
    entity_id BIGINT,
    current_step INTEGER,
    status VARCHAR(20),
    started_at TIMESTAMP,
    completed_at TIMESTAMP,
    data TEXT,
    community_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS forensics.bitemporal_ledger_events (
    event_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    flat_id BIGINT NOT NULL,
    unit_code VARCHAR(40) NOT NULL,
    stream_version BIGINT NOT NULL,
    global_seq BIGINT NOT NULL,
    event_type VARCHAR(60) NOT NULL,
    effective_date DATE NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    signed_amount_paise BIGINT NOT NULL,
    causes_event_id UUID,
    reason_code VARCHAR(160),
    actor_name VARCHAR(120) NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    lines_json TEXT NOT NULL,
    prev_event_hash VARCHAR(64) NOT NULL,
    event_hash VARCHAR(64) NOT NULL
);

CREATE TABLE IF NOT EXISTS forensics.external_merkle_anchors (
    anchor_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    seq_from BIGINT NOT NULL,
    seq_to BIGINT NOT NULL,
    event_count INTEGER NOT NULL,
    head_hash VARCHAR(64) NOT NULL,
    merkle_root VARCHAR(64) NOT NULL,
    ecdsa_signature VARCHAR(256) NOT NULL,
    worm_bucket_uri VARCHAR(240) NOT NULL,
    object_lock_mode VARCHAR(30) NOT NULL,
    retention_until TIMESTAMP WITH TIME ZONE NOT NULL,
    anchored_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS forensics.ledger_checkpoints (
    checkpoint_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    flat_id BIGINT NOT NULL,
    unit_code VARCHAR(40) NOT NULL,
    checkpoint_date DATE NOT NULL,
    recorded_cutoff TIMESTAMP WITH TIME ZONE NOT NULL,
    stream_version BIGINT NOT NULL,
    balance_paise BIGINT NOT NULL,
    state_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS forensics.worm_audit_events (
    audit_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    seq_no BIGINT NOT NULL,
    action_type VARCHAR(60) NOT NULL,
    risk_tier VARCHAR(20) NOT NULL,
    resource_type VARCHAR(50) NOT NULL,
    resource_id VARCHAR(100) NOT NULL,
    actor_id BIGINT NOT NULL,
    actor_name VARCHAR(120) NOT NULL,
    checker_id BIGINT,
    checker_name VARCHAR(120),
    reason VARCHAR(300) NOT NULL,
    old_value_json TEXT NOT NULL,
    new_value_json TEXT NOT NULL,
    tombstoned BOOLEAN NOT NULL,
    ip_address VARCHAR(64) NOT NULL,
    correlation_id VARCHAR(100) NOT NULL,
    prev_hash VARCHAR(64) NOT NULL,
    record_hash VARCHAR(64) NOT NULL,
    ecdsa_signature VARCHAR(256) NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS content_reports (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    target_type VARCHAR(30) NOT NULL,
    target_id BIGINT NOT NULL,
    reporter_id BIGINT NOT NULL,
    reason VARCHAR(30) NOT NULL,
    details VARCHAR(1000),
    status VARCHAR(20) NOT NULL,
    escalated_ticket_id BIGINT,
    resolved_by BIGINT,
    resolution_note VARCHAR(500),
    created_at TIMESTAMP,
    resolved_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS forum_post_likes (
    id BIGSERIAL PRIMARY KEY,
    post_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_product_allergen (
    id BIGSERIAL PRIMARY KEY,
    vendor_product_id BIGINT NOT NULL,
    allergen_name VARCHAR(80) NOT NULL,
    severity VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_product_attribute (
    id BIGSERIAL PRIMARY KEY,
    vendor_product_id BIGINT NOT NULL,
    attribute_key VARCHAR(80) NOT NULL,
    attribute_value VARCHAR(200) NOT NULL,
    unit VARCHAR(30),
    display_order INTEGER NOT NULL,
    is_searchable BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_product_catalog_profile (
    id BIGSERIAL PRIMARY KEY,
    vendor_product VARCHAR(255),
    capability_type VARCHAR(50) NOT NULL,
    shelf_life_hours INTEGER,
    storage_instruction TEXT,
    origin_state VARCHAR(60),
    origin_district VARCHAR(60),
    is_organic BOOLEAN NOT NULL,
    organic_cert_number VARCHAR(80),
    is_pesticide_free BOOLEAN NOT NULL,
    is_antibiotic_free BOOLEAN NOT NULL,
    is_hormone_free BOOLEAN NOT NULL,
    min_order_qty NUMERIC(10,3) NOT NULL,
    max_order_qty NUMERIC(10,3),
    order_unit VARCHAR(30) NOT NULL,
    business_model VARCHAR(40) NOT NULL,
    inventory_owner_type VARCHAR(40) NOT NULL,
    fulfilment_owner_type VARCHAR(40) NOT NULL,
    delivery_mode VARCHAR(40) NOT NULL,
    seller_of_record VARCHAR(120),
    fresh_category VARCHAR(40),
    pricing_mode VARCHAR(40) NOT NULL,
    expiry_at TIMESTAMP WITH TIME ZONE,
    auto_delisted BOOLEAN NOT NULL,
    cut_type VARCHAR(40),
    weight_variance_grams INTEGER,
    slaughter_date VARCHAR(255),
    is_fresh_never_frozen BOOLEAN,
    grade_type VARCHAR(20),
    sourcing VARCHAR(40),
    cut_style VARCHAR(40),
    prepared_at TIMESTAMP WITH TIME ZONE,
    use_by_hours INTEGER,
    fermentation_hours INTEGER,
    best_before_hours INTEGER,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_product_nutrition (
    id BIGSERIAL PRIMARY KEY,
    vendor_product VARCHAR(255),
    serving_size_grams NUMERIC(8,2),
    calories_kcal NUMERIC(8,2),
    protein_g NUMERIC(8,2),
    carbohydrates_g NUMERIC(8,2),
    fat_g NUMERIC(8,2),
    saturated_fat_g NUMERIC(8,2),
    fibre_g NUMERIC(8,2),
    sodium_mg NUMERIC(8,2),
    sugar_g NUMERIC(8,2),
    micronutrients JSONB,
    dietitian_certified BOOLEAN NOT NULL,
    dietitian_name VARCHAR(120),
    certification_number VARCHAR(60),
    certified_on DATE,
    fssai_label_compliant BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_product_pricing (
    id BIGSERIAL PRIMARY KEY,
    vendor_product_id BIGINT NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    vendor_cost_price NUMERIC(12,2) NOT NULL,
    mana_commission_pct NUMERIC(5,2) NOT NULL,
    delivery_fee NUMERIC(10,2) NOT NULL,
    packaging_fee NUMERIC(10,2) NOT NULL,
    gst_rate_pct NUMERIC(5,2) NOT NULL,
    resident_selling_price NUMERIC(12,2) NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_by_vendor_id BIGINT,
    admin_approved BOOLEAN NOT NULL,
    admin_approved_by BIGINT,
    admin_approved_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_city (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(20) NOT NULL,
    name VARCHAR(100) NOT NULL,
    state VARCHAR(100) NOT NULL,
    country VARCHAR(100) NOT NULL,
    timezone VARCHAR(50) NOT NULL,
    operating_hours VARCHAR(60) NOT NULL,
    default_cutoff_time VARCHAR(255) NOT NULL,
    allowed_payment_methods VARCHAR(255) NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_fulfilment_location (
    id BIGSERIAL PRIMARY KEY,
    city_id BIGINT NOT NULL,
    zone_id BIGINT,
    name VARCHAR(120) NOT NULL,
    location_type VARCHAR(50) NOT NULL,
    address_line1 VARCHAR(255),
    postal_code VARCHAR(10),
    latitude DOUBLE PRECISION,
    longitude DOUBLE PRECISION,
    contact_person VARCHAR(100),
    contact_phone VARCHAR(20),
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_sector (
    id BIGSERIAL PRIMARY KEY,
    city_id BIGINT NOT NULL,
    zone_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    code VARCHAR(60) NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_service_zone (
    id BIGSERIAL PRIMARY KEY,
    city_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    code VARCHAR(50) NOT NULL,
    is_active BOOLEAN NOT NULL,
    delivery_cutoff_time TIME NOT NULL,
    polygon TEXT,
    min_order_amount VARCHAR(255) NOT NULL,
    delivery_fee VARCHAR(255) NOT NULL,
    free_delivery_above VARCHAR(255) NOT NULL,
    estimated_delivery_minutes INTEGER NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_service_zone_postal_code (
    id BIGSERIAL PRIMARY KEY,
    zone_id BIGINT NOT NULL,
    postal_code VARCHAR(10) NOT NULL,
    locality VARCHAR(100)
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_delivery_attempt_log (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    fulfilment_group_id BIGINT,
    is_perishable BOOLEAN NOT NULL,
    call_attempts INTEGER NOT NULL,
    door_wait_minutes INTEGER NOT NULL,
    status VARCHAR(40) NOT NULL,
    failure_reason VARCHAR(255),
    failed_at TIMESTAMP WITH TIME ZONE,
    next_retry_at TIMESTAMP WITH TIME ZONE,
    auto_refund_triggered BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_delivery_batch (
    id BIGSERIAL PRIMARY KEY,
    batch_code VARCHAR(60) NOT NULL,
    community_id BIGINT NOT NULL,
    delivery_date DATE NOT NULL,
    handling_class VARCHAR(40) NOT NULL,
    assigned_runner_id BIGINT,
    status VARCHAR(40) NOT NULL,
    dispatched_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_delivery_item (
    id BIGSERIAL PRIMARY KEY,
    delivery_batch_id BIGINT NOT NULL,
    commerce_order_id BIGINT,
    customer_name VARCHAR(120),
    tower VARCHAR(40),
    flat_no VARCHAR(30),
    sort_sequence INTEGER NOT NULL,
    handover_status VARCHAR(40) NOT NULL,
    delivered_at TIMESTAMP WITH TIME ZONE,
    proof_image_url TEXT,
    notes VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_purchase_order (
    id BIGSERIAL PRIMARY KEY,
    po_number VARCHAR(60) NOT NULL,
    vms_vendor_id BIGINT NOT NULL,
    target_delivery_date DATE NOT NULL,
    status VARCHAR(40) NOT NULL,
    total_amount NUMERIC(14,2) NOT NULL,
    notes VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_purchase_order_item (
    id BIGSERIAL PRIMARY KEY,
    purchase_order_id BIGINT NOT NULL,
    vendor_product_id BIGINT NOT NULL,
    quantity NUMERIC(10,2) NOT NULL,
    unit_cost NUMERIC(10,2) NOT NULL,
    total_cost NUMERIC(12,2) NOT NULL,
    demand_source VARCHAR(40) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_vendor_settlement (
    id BIGSERIAL PRIMARY KEY,
    settlement_reference VARCHAR(80) NOT NULL,
    vms_vendor_id BIGINT NOT NULL,
    settlement_period_start DATE NOT NULL,
    settlement_period_end DATE NOT NULL,
    gross_sales_amount NUMERIC(14,2) NOT NULL,
    mana_commission_amount NUMERIC(14,2) NOT NULL,
    delivery_fees_collected NUMERIC(14,2) NOT NULL,
    gateway_fees_deducted NUMERIC(14,2) NOT NULL,
    tds_deducted_amount NUMERIC(14,2) NOT NULL,
    gst_on_commission_amount NUMERIC(14,2) NOT NULL,
    refund_clawbacks_amount NUMERIC(14,2) NOT NULL,
    business_model VARCHAR(40),
    returns_amount NUMERIC(14,2) NOT NULL,
    penalties_amount NUMERIC(14,2) NOT NULL,
    one_p_margin_amount NUMERIC(14,2) NOT NULL,
    net_payable_amount NUMERIC(14,2) NOT NULL,
    status VARCHAR(40) NOT NULL,
    payout_utr_reference VARCHAR(100),
    processed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_fulfilment_group (
    id BIGSERIAL PRIMARY KEY,
    group_reference VARCHAR(50) NOT NULL,
    order_id BIGINT NOT NULL,
    group_number INTEGER NOT NULL,
    vendor_id BIGINT,
    fulfilment_owner_type VARCHAR(50) NOT NULL,
    delivery_mode VARCHAR(50) NOT NULL,
    status VARCHAR(50) NOT NULL,
    fulfilment_location_id BIGINT,
    target_delivery_time TIMESTAMP WITH TIME ZONE,
    dispatched_at TIMESTAMP WITH TIME ZONE,
    delivered_at TIMESTAMP WITH TIME ZONE,
    tracking_reference VARCHAR(100),
    handover_otp VARCHAR(10),
    qr_code_token VARCHAR(255),
    subtotal_amount NUMERIC(12,2) NOT NULL,
    total_weight_g NUMERIC(12,2) NOT NULL,
    requires_cold_chain BOOLEAN NOT NULL,
    dietary_category VARCHAR(30) NOT NULL,
    failed_otp_attempts INTEGER NOT NULL,
    is_handover_locked BOOLEAN NOT NULL,
    metadata_json JSONB,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_fulfilment_item (
    id BIGSERIAL PRIMARY KEY,
    fulfilment_group_id BIGINT NOT NULL,
    order_item_id BIGINT NOT NULL,
    vendor_product_id BIGINT,
    batch_id BIGINT,
    requested_quantity NUMERIC(12,3) NOT NULL,
    picked_quantity NUMERIC(12,3),
    unit_of_measure VARCHAR(20) NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    billed_price NUMERIC(12,2) NOT NULL,
    is_weight_adjusted BOOLEAN NOT NULL,
    status VARCHAR(50) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_substitution_offer (
    id BIGSERIAL PRIMARY KEY,
    offer_ref VARCHAR(80) NOT NULL,
    order_id BIGINT NOT NULL,
    fulfilment_item_id BIGINT,
    resident_user_id BIGINT NOT NULL,
    original_sku VARCHAR(80) NOT NULL,
    original_name VARCHAR(200),
    substitute_sku VARCHAR(80) NOT NULL,
    substitute_name VARCHAR(200),
    price_adjustment NUMERIC(10,2) NOT NULL,
    status VARCHAR(30) NOT NULL,
    notification_message TEXT,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    responded_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_product_wastage (
    id BIGSERIAL PRIMARY KEY,
    wastage_reference VARCHAR(50) NOT NULL,
    vendor_product_id BIGINT NOT NULL,
    batch_id BIGINT,
    fulfilment_location_id BIGINT,
    quantity NUMERIC(12,3) NOT NULL,
    unit_of_measure VARCHAR(20) NOT NULL,
    cost_price_per_unit NUMERIC(12,2) NOT NULL,
    total_loss_amount NUMERIC(12,2) NOT NULL,
    wastage_category VARCHAR(50) NOT NULL,
    notes TEXT,
    disposal_method VARCHAR(100),
    recorded_by_user_id BIGINT NOT NULL,
    recorded_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_replenishment_suggestion (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    location_id BIGINT,
    sku_id VARCHAR(80) NOT NULL,
    vendor_product_id BIGINT,
    trailing_7d_qty NUMERIC(12,3) NOT NULL,
    reorder_point_qty NUMERIC(12,3) NOT NULL,
    current_stock_qty NUMERIC(12,3) NOT NULL,
    suggested_order_qty NUMERIC(12,3) NOT NULL,
    status VARCHAR(30) NOT NULL,
    calculated_for_date DATE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_stock_movement (
    id BIGSERIAL PRIMARY KEY,
    vendor_product_id BIGINT NOT NULL,
    batch_id BIGINT,
    fulfilment_location_id BIGINT,
    movement_type VARCHAR(50) NOT NULL,
    quantity NUMERIC(12,3) NOT NULL,
    balance_after NUMERIC(12,3) NOT NULL,
    unit_of_measure VARCHAR(20) NOT NULL,
    reference_type VARCHAR(50),
    reference_id VARCHAR(100),
    created_by_user_id BIGINT,
    notes VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_stock_reservation (
    id BIGSERIAL PRIMARY KEY,
    reservation_token VARCHAR(80) NOT NULL,
    order_id BIGINT,
    user_id BIGINT NOT NULL,
    sku_id VARCHAR(80) NOT NULL,
    location_id BIGINT NOT NULL,
    quantity NUMERIC(12,3) NOT NULL,
    status VARCHAR(30) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    released_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_stock_transfer (
    id BIGSERIAL PRIMARY KEY,
    transfer_ref VARCHAR(60) NOT NULL,
    sku_id VARCHAR(80) NOT NULL,
    vendor_product_id BIGINT,
    source_location_id BIGINT NOT NULL,
    destination_location_id BIGINT NOT NULL,
    quantity NUMERIC(12,3) NOT NULL,
    status VARCHAR(30) NOT NULL,
    requested_by BIGINT,
    notes TEXT,
    completed_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_batch_quality_check (
    id BIGSERIAL PRIMARY KEY,
    batch_id BIGINT NOT NULL,
    check_name VARCHAR(100) NOT NULL,
    measured_value VARCHAR(100) NOT NULL,
    is_passed BOOLEAN NOT NULL,
    checked_by_user_id BIGINT NOT NULL,
    checked_at TIMESTAMP WITH TIME ZONE NOT NULL,
    notes VARCHAR(500)
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_batch_release (
    id BIGSERIAL PRIMARY KEY,
    batch VARCHAR(255),
    released_by_user_id BIGINT NOT NULL,
    release_decision VARCHAR(30) NOT NULL,
    temperature_verified_celsius NUMERIC(4,1) NOT NULL,
    released_at TIMESTAMP WITH TIME ZONE NOT NULL,
    remarks VARCHAR(500)
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_batch_temperature_log (
    id BIGSERIAL PRIMARY KEY,
    batch_id BIGINT NOT NULL,
    logged_temp_celsius NUMERIC(4,1) NOT NULL,
    location_tag VARCHAR(100) NOT NULL,
    logged_by_user_id BIGINT,
    logged_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_processing_batch (
    id BIGSERIAL PRIMARY KEY,
    batch_number VARCHAR(80) NOT NULL,
    recipe_id BIGINT,
    vms_vendor_id BIGINT NOT NULL,
    vendor_product_id BIGINT NOT NULL,
    production_date DATE NOT NULL,
    raw_material_input_qty NUMERIC(10,2) NOT NULL,
    actual_output_qty NUMERIC(10,2) NOT NULL,
    actual_yield_percent NUMERIC(5,2) NOT NULL,
    wastage_qty NUMERIC(10,2) NOT NULL,
    wastage_reason VARCHAR(255),
    status VARCHAR(40) NOT NULL,
    storage_temp_celsius NUMERIC(4,1),
    expiry_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
    notes TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_processing_recipe (
    id BIGSERIAL PRIMARY KEY,
    vms_vendor_id BIGINT NOT NULL,
    recipe_code VARCHAR(60) NOT NULL,
    recipe_name VARCHAR(150) NOT NULL,
    output_product_id BIGINT NOT NULL,
    target_output_unit VARCHAR(30) NOT NULL,
    expected_yield_percent NUMERIC(5,2) NOT NULL,
    storage_temp_min_celsius NUMERIC(4,1) NOT NULL,
    storage_temp_max_celsius NUMERIC(4,1) NOT NULL,
    shelf_life_hours INTEGER NOT NULL,
    instructions TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_product_recall (
    id BIGSERIAL PRIMARY KEY,
    recall_reference VARCHAR(50) NOT NULL,
    batch_id BIGINT,
    vendor_product_id BIGINT NOT NULL,
    severity VARCHAR(30) NOT NULL,
    reason VARCHAR(255) NOT NULL,
    detailed_root_cause TEXT,
    initiated_by_user_id BIGINT NOT NULL,
    initiated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    status VARCHAR(50) NOT NULL,
    affected_orders_count INTEGER NOT NULL,
    affected_customers_count INTEGER NOT NULL,
    total_units_recalled NUMERIC(12,3) NOT NULL,
    total_refund_amount NUMERIC(12,2) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_product_recall_order (
    id BIGSERIAL PRIMARY KEY,
    recall_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    fulfilment_item_id BIGINT,
    quantity NUMERIC(12,3) NOT NULL,
    refund_amount NUMERIC(12,2) NOT NULL,
    customer_notified BOOLEAN NOT NULL,
    refund_processed BOOLEAN NOT NULL,
    wallet_transaction_ref VARCHAR(100),
    notification_sent_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS fresh_vendor_capability (
    id BIGSERIAL PRIMARY KEY,
    vms_vendor_id BIGINT NOT NULL,
    capability_type VARCHAR(50) NOT NULL,
    status VARCHAR(30) NOT NULL,
    approved_by_user_id BIGINT,
    approved_at TIMESTAMP,
    rejection_reason VARCHAR(500),
    fssai_license_number VARCHAR(100),
    fssai_valid_until DATE,
    facility_address VARCHAR(500),
    cold_storage_available BOOLEAN NOT NULL,
    daily_capacity_units INTEGER NOT NULL,
    operating_days VARCHAR(50) NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_vendor_document (
    id BIGSERIAL PRIMARY KEY,
    vms_vendor_id BIGINT NOT NULL,
    document_type VARCHAR(60) NOT NULL,
    document_number VARCHAR(100),
    valid_from DATE,
    valid_to DATE,
    file_key VARCHAR(500),
    file_url VARCHAR(500),
    status VARCHAR(30) NOT NULL,
    verified_by_user_id BIGINT,
    verified_at TIMESTAMP WITH TIME ZONE,
    rejection_reason VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS fresh_vendor_service_area (
    id BIGSERIAL PRIMARY KEY,
    vms_vendor_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    cutoff_time TIME NOT NULL,
    morning_delivery_slot VARCHAR(50) NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_vendor_service_zone (
    id BIGSERIAL PRIMARY KEY,
    vms_vendor_id BIGINT NOT NULL,
    service_zone_id BIGINT NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS fresh_vendor_staff (
    id BIGSERIAL PRIMARY KEY,
    vms_vendor_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    vendor_role VARCHAR(40) NOT NULL,
    is_active BOOLEAN NOT NULL,
    invited_by BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.fresh_weight_adjustment_log (
    id BIGSERIAL PRIMARY KEY,
    adjustment_reference VARCHAR(60) NOT NULL,
    fulfilment_item_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    requested_weight_g NUMERIC(12,3) NOT NULL,
    actual_weight_g NUMERIC(12,3) NOT NULL,
    weight_difference_g NUMERIC(12,3) NOT NULL,
    weight_difference_pct NUMERIC(6,2) NOT NULL,
    max_tolerance_pct NUMERIC(6,2) NOT NULL,
    original_amount NUMERIC(12,2) NOT NULL,
    adjusted_amount NUMERIC(12,2) NOT NULL,
    refund_or_charge_amount NUMERIC(12,2) NOT NULL,
    adjustment_status VARCHAR(50) NOT NULL,
    reason VARCHAR(255),
    weighed_by_user_id BIGINT,
    wallet_transaction_ref VARCHAR(100),
    is_surcharge_pending BOOLEAN NOT NULL,
    pending_surcharge_amount NUMERIC(10,2) NOT NULL,
    weighed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS breakfast_combo (
    id BIGSERIAL PRIMARY KEY,
    combo_code VARCHAR(64) NOT NULL,
    name VARCHAR(200) NOT NULL,
    description TEXT,
    category VARCHAR(50) NOT NULL,
    base_price NUMERIC(12,2) NOT NULL,
    discounted_price NUMERIC(12,2),
    image_url TEXT,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS breakfast_combo_item (
    id BIGSERIAL PRIMARY KEY,
    combo_id BIGINT NOT NULL,
    product_id VARCHAR(64) NOT NULL,
    product_name VARCHAR(200) NOT NULL,
    item_role VARCHAR(50) NOT NULL,
    default_quantity INTEGER NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    is_mandatory BOOLEAN NOT NULL,
    is_customizable BOOLEAN NOT NULL,
    allowed_substitutes TEXT,
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS daily_basket (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    is_active BOOLEAN NOT NULL,
    is_paused BOOLEAN NOT NULL,
    pause_start_date DATE,
    pause_end_date DATE,
    skip_next_date DATE,
    prepaid_end_date DATE,
    paused_credit_days INTEGER NOT NULL,
    subscription_template_id BIGINT,
    frequency VARCHAR(30) NOT NULL,
    delivery_slot VARCHAR(60) NOT NULL,
    delivery_address TEXT,
    notes TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS daily_basket_item (
    id BIGSERIAL PRIMARY KEY,
    basket_id BIGINT NOT NULL,
    product_id VARCHAR(64) NOT NULL,
    product_name VARCHAR(200) NOT NULL,
    quantity INTEGER NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    category VARCHAR(50) NOT NULL,
    execution_mode VARCHAR(50) NOT NULL,
    mon BOOLEAN NOT NULL,
    tue BOOLEAN NOT NULL,
    wed BOOLEAN NOT NULL,
    thu BOOLEAN NOT NULL,
    fri BOOLEAN NOT NULL,
    sat BOOLEAN NOT NULL,
    sun BOOLEAN NOT NULL,
    days_of_week VARCHAR(80) NOT NULL,
    is_active BOOLEAN NOT NULL,
    special_instructions TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS food_production_batch (
    id BIGSERIAL PRIMARY KEY,
    batch_number VARCHAR(80) NOT NULL,
    product_id VARCHAR(64) NOT NULL,
    product_name VARCHAR(200) NOT NULL,
    vendor_id VARCHAR(64) NOT NULL,
    production_date DATE NOT NULL,
    batch_quantity INTEGER NOT NULL,
    storage_temp_celsius NUMERIC(4,1),
    batch_status VARCHAR(40) NOT NULL,
    expiry_date_time TIMESTAMP NOT NULL,
    released_at TIMESTAMP,
    released_by VARCHAR(100),
    notes TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS fresh_food_product_config (
    id BIGSERIAL PRIMARY KEY,
    product_id VARCHAR(64) NOT NULL,
    name VARCHAR(200) NOT NULL,
    description TEXT,
    category VARCHAR(50) NOT NULL,
    execution_mode VARCHAR(50) NOT NULL,
    unit VARCHAR(50) NOT NULL,
    pack_size VARCHAR(50),
    unit_price NUMERIC(12,2) NOT NULL,
    shelf_life_hours INTEGER NOT NULL,
    storage_temp_min NUMERIC(4,1) NOT NULL,
    storage_temp_max NUMERIC(4,1) NOT NULL,
    min_order_lead_hours INTEGER NOT NULL,
    image_url TEXT,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vendor_production_capacity (
    id BIGSERIAL PRIMARY KEY,
    vendor_id VARCHAR(64) NOT NULL,
    vendor_name VARCHAR(150),
    product_id VARCHAR(64) NOT NULL,
    product_name VARCHAR(200),
    production_date DATE NOT NULL,
    max_capacity INTEGER NOT NULL,
    reserved_quantity INTEGER NOT NULL,
    available_quantity INTEGER NOT NULL,
    is_sold_out BOOLEAN NOT NULL,
    version BIGINT NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS user_connections (
    id BIGSERIAL PRIMARY KEY,
    requester_id BIGINT NOT NULL,
    addressee_id BIGINT NOT NULL,
    origin_community_id BIGINT,
    status VARCHAR(20) NOT NULL,
    retain_on_move_out BOOLEAN NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS buying_group (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(255) NOT NULL,
    tower VARCHAR(255),
    block VARCHAR(255),
    leader_id BIGINT NOT NULL,
    description TEXT,
    total_saved NUMERIC(12,2),
    member_count INTEGER,
    active_deals_count INTEGER,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS group_buy_demand (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    created_by_user_id BIGINT NOT NULL,
    title VARCHAR(150) NOT NULL,
    category VARCHAR(80) NOT NULL,
    description TEXT,
    interested_residents INTEGER NOT NULL,
    expected_qty INTEGER,
    upvotes_count INTEGER NOT NULL,
    target_upvotes INTEGER,
    preferred_price_min NUMERIC(12,2),
    preferred_price_max NUMERIC(12,2),
    preferred_brand VARCHAR(100),
    preferred_pack_size VARCHAR(50),
    status VARCHAR(50) NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS group_buy_demand_offer (
    id BIGSERIAL PRIMARY KEY,
    demand_id BIGINT NOT NULL,
    vendor_id VARCHAR(60),
    vendor_name VARCHAR(120) NOT NULL,
    vendor_rating DOUBLE PRECISION,
    vendor_verified BOOLEAN,
    offered_price NUMERIC(12,2) NOT NULL,
    minimum_qty INTEGER NOT NULL,
    maximum_qty INTEGER,
    delivery_date DATE,
    is_best_value BOOLEAN,
    terms TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS group_buy_order (
    id BIGSERIAL PRIMARY KEY,
    order_number VARCHAR(40) NOT NULL,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    deal_id BIGINT NOT NULL,
    deal_title VARCHAR(255) NOT NULL,
    quantity INTEGER NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    total_amount NUMERIC(12,2) NOT NULL,
    savings_amount NUMERIC(12,2),
    status VARCHAR(50) NOT NULL,
    payment_status VARCHAR(30),
    payment_method VARCHAR(50),
    transaction_id VARCHAR(100),
    payment_timestamp TIMESTAMP,
    qr_token VARCHAR(100),
    pickup_point VARCHAR(255),
    pickup_date TIMESTAMP,
    escrow_hold_amount NUMERIC(12,2),
    delivery_address VARCHAR(255),
    delivery_otp VARCHAR(10),
    delivery_partner_name VARCHAR(100),
    delivery_partner_phone VARCHAR(30),
    tracking_number VARCHAR(80),
    delivery_timestamp TIMESTAMP,
    refund_amount NUMERIC(12,2),
    refund_reason VARCHAR(255),
    refund_timestamp TIMESTAMP,
    tier_price_refund_amount NUMERIC(12,2),
    settlement_id BIGINT,
    is_settled BOOLEAN,
    special_notes VARCHAR(255),
    collector_pin VARCHAR(10),
    collector_name VARCHAR(100),
    collector_relation VARCHAR(50),
    commerce_order_id BIGINT,
    reserved_until TIMESTAMP,
    legacy_unverified BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS group_buy_deal (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    category VARCHAR(80) NOT NULL,
    sub_category VARCHAR(80),
    description TEXT,
    image_url VARCHAR(255),
    vendor_name VARCHAR(120) NOT NULL,
    vendor_id VARCHAR(60),
    vendor_rating DOUBLE PRECISION,
    vendor_verified BOOLEAN,
    pricing_model VARCHAR(50) NOT NULL,
    pricing_type VARCHAR(50) NOT NULL,
    mrp NUMERIC(12,2) NOT NULL,
    standard_price NUMERIC(12,2) NOT NULL,
    current_price NUMERIC(12,2) NOT NULL,
    current_tier_price NUMERIC(12,2),
    committed_qty INTEGER NOT NULL,
    reserved_qty INTEGER,
    version BIGINT,
    target_qty INTEGER NOT NULL,
    current_participants INTEGER NOT NULL,
    target_participants INTEGER,
    inventory_remaining INTEGER,
    moq_label VARCHAR(100),
    deal_status VARCHAR(50) NOT NULL,
    deal_ends_at TIMESTAMP NOT NULL,
    price_locked_at TIMESTAMP,
    pickup_point VARCHAR(150),
    pickup_date TIMESTAMP,
    fulfillment_type VARCHAR(50),
    payment_type VARCHAR(50),
    is_trending BOOLEAN,
    is_almost_unlocked BOOLEAN,
    is_festival_deal BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS group_buy_settlement (
    id BIGSERIAL PRIMARY KEY,
    deal_id BIGINT NOT NULL,
    deal_title VARCHAR(255) NOT NULL,
    community_id BIGINT NOT NULL,
    vendor_id VARCHAR(255) NOT NULL,
    vendor_name VARCHAR(255) NOT NULL,
    total_orders INTEGER NOT NULL,
    total_quantity INTEGER NOT NULL,
    gross_sales_amount NUMERIC(12,2) NOT NULL,
    platform_commission_rate NUMERIC(5,2) NOT NULL,
    platform_commission_amount NUMERIC(12,2) NOT NULL,
    community_reserve_rate NUMERIC(5,2) NOT NULL,
    community_reserve_amount NUMERIC(12,2) NOT NULL,
    tier_refunds_total NUMERIC(12,2) NOT NULL,
    net_vendor_payout NUMERIC(12,2) NOT NULL,
    settlement_status VARCHAR(30) NOT NULL,
    payout_reference VARCHAR(255),
    settled_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS group_buy_deal_tier (
    id BIGSERIAL PRIMARY KEY,
    deal_id BIGINT NOT NULL,
    min_qty INTEGER NOT NULL,
    max_qty INTEGER,
    price NUMERIC(12,2) NOT NULL,
    label VARCHAR(60)
);

CREATE TABLE IF NOT EXISTS group_buy_order_disputes (
    id BIGSERIAL PRIMARY KEY,
    dispute_number VARCHAR(50) NOT NULL,
    order_id VARCHAR(50) NOT NULL,
    deal_id VARCHAR(50),
    deal_title VARCHAR(200),
    user_id BIGINT NOT NULL,
    resident_name VARCHAR(100),
    flat_number VARCHAR(50),
    reason VARCHAR(50) NOT NULL,
    requested_resolution VARCHAR(50),
    claim_amount NUMERIC(12,2) NOT NULL,
    description TEXT,
    status VARCHAR(30) NOT NULL,
    resolved_at TIMESTAMP,
    vendor_response TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS group_buy_order_reviews (
    id BIGSERIAL PRIMARY KEY,
    order_id VARCHAR(50) NOT NULL,
    deal_id VARCHAR(50) NOT NULL,
    user_id BIGINT NOT NULL,
    resident_name VARCHAR(100),
    product_rating INTEGER NOT NULL,
    delivery_rating INTEGER NOT NULL,
    comment TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS guard_profile (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    user_id BIGINT,
    full_name VARCHAR(200) NOT NULL,
    phone VARCHAR(20),
    employee_id VARCHAR(50),
    assigned_gate VARCHAR(100),
    status VARCHAR(20) NOT NULL,
    notes TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS guard_shift (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    guard_id BIGINT NOT NULL,
    shift_date DATE NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    gate VARCHAR(100),
    status VARCHAR(20) NOT NULL,
    check_in_time TIMESTAMP,
    check_out_time TIMESTAMP,
    notes TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS delta_sync_cursors (
    id BIGSERIAL PRIMARY KEY,
    device_id VARCHAR(255),
    guard_id VARCHAR(255),
    community_id VARCHAR(255),
    sync_entity VARCHAR(50),
    last_cursor VARCHAR(255),
    last_sync_at TIMESTAMP,
    records_synced BIGINT,
    tombstones_purged BIGINT,
    bytes_transferred BIGINT,
    bloom_filter_size_bytes BIGINT,
    bloom_filter_false_positive_rate DOUBLE PRECISION,
    total_device_storage_mb BIGINT,
    used_cache_mb BIGINT,
    evicted_records BIGINT,
    status VARCHAR(50),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS guard_gamification_events (
    id BIGSERIAL PRIMARY KEY,
    guard_id BIGINT,
    guard_name VARCHAR(255),
    community_id VARCHAR(255),
    achievement_type VARCHAR(50),
    points_awarded INTEGER,
    description VARCHAR(255),
    earned_at TIMESTAMP,
    badge_level VARCHAR(50),
    badge_name VARCHAR(255),
    notified BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS guard_profiles (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    guard_name VARCHAR(255),
    guard_code VARCHAR(255),
    phone VARCHAR(255),
    agency_name VARCHAR(255),
    photo_url VARCHAR(255),
    rank VARCHAR(50),
    assigned_gate_id VARCHAR(255),
    assigned_gate_name VARCHAR(255),
    joining_date DATE,
    biometric_registered BOOLEAN,
    is_active BOOLEAN,
    total_shifts_completed INTEGER,
    incidents_closed INTEGER,
    gamification_points INTEGER,
    performance_tier VARCHAR(50),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS handover_checklist_items (
    id BIGSERIAL PRIMARY KEY,
    handover_id BIGINT,
    category VARCHAR(50),
    item_description VARCHAR(255),
    count INTEGER,
    priority VARCHAR(50),
    item_status VARCHAR(50),
    outgoing_confirmed BOOLEAN,
    incoming_acknowledged BOOLEAN,
    action_required VARCHAR(255),
    remarks VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS shift_handovers (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    outgoing_guard_id BIGINT,
    outgoing_guard_name VARCHAR(255),
    incoming_guard_id BIGINT,
    incoming_guard_name VARCHAR(255),
    gate_id VARCHAR(255),
    gate_name VARCHAR(255),
    handover_initiated_at TIMESTAMP,
    handover_completed_at TIMESTAMP,
    visitors_still_inside INTEGER,
    uncollected_packages INTEGER,
    open_incidents INTEGER,
    pending_deliveries INTEGER,
    broken_equipment_count INTEGER,
    open_items_summary VARCHAR(2000),
    outgoing_acknowledged BOOLEAN,
    incoming_acknowledged BOOLEAN,
    supervisor_verified BOOLEAN,
    supervisor_name VARCHAR(255),
    outgoing_selfie_url VARCHAR(255),
    incoming_selfie_url VARCHAR(255),
    outgoing_biometric_verified BOOLEAN,
    incoming_biometric_verified BOOLEAN,
    status VARCHAR(50),
    remarks VARCHAR(1000),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS shift_rosters (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    guard_id BIGINT,
    guard_name VARCHAR(255),
    gate_id VARCHAR(255),
    gate_name VARCHAR(255),
    shift_type VARCHAR(50),
    shift_date DATE,
    scheduled_start TIME,
    scheduled_end TIME,
    actual_clock_in TIME,
    actual_clock_out TIME,
    clock_in_method VARCHAR(50),
    selfie_url VARCHAR(255),
    biometric_verified BOOLEAN,
    late_arrival BOOLEAN,
    late_minutes INTEGER,
    status VARCHAR(50),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS attendance_payroll_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    guard_name VARCHAR(255),
    agency_name VARCHAR(255),
    total_shifts INTEGER,
    present_days INTEGER,
    absent_days INTEGER,
    overtime_hours DOUBLE PRECISION,
    basic_salary DOUBLE PRECISION,
    overtime_pay DOUBLE PRECISION,
    deductions DOUBLE PRECISION,
    net_pay DOUBLE PRECISION,
    esic_applied BOOLEAN,
    pf_deducted BOOLEAN,
    esic_amount DOUBLE PRECISION,
    pf_amount DOUBLE PRECISION,
    payslip_generated BOOLEAN,
    payment_mode VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS patrol_compliance_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    guard_name VARCHAR(255),
    route_name VARCHAR(255),
    total_checkpoints INTEGER,
    scanned_checkpoints INTEGER,
    missed_checkpoints INTEGER,
    gps_tracking_enabled BOOLEAN,
    route_deviation_detected BOOLEAN,
    deviation_meters DOUBLE PRECISION,
    scan_method VARCHAR(255),
    night_vision_photo_taken BOOLEAN,
    panic_button_tested BOOLEAN,
    patrol_duration_minutes INTEGER,
    expected_duration_minutes INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS shift_handover_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    outgoing_guard VARCHAR(255),
    incoming_guard VARCHAR(255),
    shift_type VARCHAR(255),
    scheduled_handover_time VARCHAR(255),
    actual_handover_time VARCHAR(255),
    delay_minutes INTEGER,
    checklist_completed BOOLEAN,
    checklist_items INTEGER,
    items_verified INTEGER,
    key_handover_logged BOOLEAN,
    patrol_route_transferred BOOLEAN,
    incident_log_reviewed BOOLEAN,
    gps_location_verified BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS corpus_fund_transactions (
    id BIGSERIAL PRIMARY KEY,
    gst_amount DOUBLE PRECISION NOT NULL,
    tds_deducted DOUBLE PRECISION,
    net_amount DOUBLE PRECISION,
    category VARCHAR(500),
    sub_category VARCHAR(255),
    transaction_date DATE,
    financial_year VARCHAR(255),
    month_number INTEGER,
    paid_to_or_received_from VARCHAR(255),
    payment_mode VARCHAR(255),
    reference_number VARCHAR(255),
    bank_account_number VARCHAR(255),
    approved_by_name VARCHAR(255),
    approved_by_role VARCHAR(255),
    approved_at TIMESTAMP,
    verified_by_name VARCHAR(255),
    verified_at TIMESTAMP,
    dispute_raised_by VARCHAR(500),
    dispute_raised_at TIMESTAMP,
    dispute_resolved_at TIMESTAMP,
    document_url VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS cutover_snapshots (
    id BIGSERIAL PRIMARY KEY,
    cutover_date DATE,
    financial_year_from VARCHAR(255),
    financial_year_to VARCHAR(255),
    total_corpus_fund DOUBLE PRECISION,
    maintenance_reserve DOUBLE PRECISION,
    sinking_fund DOUBLE PRECISION,
    repair_fund DOUBLE PRECISION,
    insurance_fund DOUBLE PRECISION,
    total_escrow_held DOUBLE PRECISION,
    total_expenses18_months DOUBLE PRECISION,
    total_vouchers INTEGER,
    verified_vouchers INTEGER,
    disputed_vouchers INTEGER,
    pending_vouchers INTEGER,
    opening_balance_rwa DOUBLE PRECISION,
    gst_input_credit_carryover DOUBLE PRECISION,
    frozen_at TIMESTAMP,
    frozen_by_name VARCHAR(255),
    builder_signatory_name VARCHAR(255),
    builder_signatory_designation VARCHAR(255),
    builder_signed_at TIMESTAMP,
    rwa_president_name VARCHAR(255),
    rwa_treasurer_name VARCHAR(255),
    rwa_signed_at TIMESTAMP,
    auditor_name VARCHAR(255),
    auditor_firm VARCHAR(255),
    audit_completed_at TIMESTAMP,
    total_flats INTEGER,
    possession_completed INTEGER,
    possession_pending INTEGER,
    handover_completion_percent DOUBLE PRECISION,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS flat_inspections (
    id BIGSERIAL PRIMARY KEY,
    floor_number INTEGER NOT NULL,
    inspector_name VARCHAR(255),
    inspector_role VARCHAR(255),
    buyer_name VARCHAR(255),
    buyer_phone VARCHAR(255),
    scheduled_at TIMESTAMP,
    started_at TIMESTAMP,
    completed_at TIMESTAMP,
    duration_minutes BIGINT,
    total_snags_found INTEGER,
    critical_snags_open INTEGER,
    major_snags_open INTEGER,
    minor_snags_open INTEGER,
    buyer_sign_off_at TIMESTAMP,
    buyer_signature_url VARCHAR(255),
    inspection_report_url VARCHAR(1000),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS snag_items (
    id BIGSERIAL PRIMARY KEY,
    floor_number INTEGER NOT NULL,
    exact_coordinates VARCHAR(255),
    photo_before_url VARCHAR(255),
    annotated_photo_url VARCHAR(255),
    photo_after_url VARCHAR(255),
    reported_by_name VARCHAR(255),
    reported_by_phone VARCHAR(255),
    reported_at TIMESTAMP,
    assigned_subcontractor_id VARCHAR(255),
    assigned_subcontractor_name VARCHAR(255),
    subcontractor_trade VARCHAR(255),
    assigned_at TIMESTAMP,
    target_resolution_date DATE,
    resolved_at TIMESTAMP,
    re_inspection_date TIMESTAMP,
    re_inspected_by_name VARCHAR(255),
    rework_count INTEGER,
    re_inspection_count INTEGER,
    buyer_acknowledged_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_ambulance_booking (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    booking_uuid UUID NOT NULL,
    resident_user_id BIGINT NOT NULL,
    patient_id UUID,
    patient_name VARCHAR(120),
    vehicle_type VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    pickup_address VARCHAR(500),
    destination_address VARCHAR(500),
    emergency_note VARCHAR(1000),
    contact_phone VARCHAR(20),
    driver_name VARCHAR(100),
    driver_phone VARCHAR(20),
    vehicle_number VARCHAR(20),
    estimated_minutes INTEGER,
    dispatched_at TIMESTAMP,
    arrived_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_appointment (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    appointment_uuid UUID NOT NULL,
    doctor_id BIGINT NOT NULL,
    doctor_id BIGINT,
    patient_id UUID NOT NULL,
    patient_name VARCHAR(150),
    booked_by_user_id BIGINT NOT NULL,
    slot_date DATE NOT NULL,
    slot_start_time TIME NOT NULL,
    slot_end_time TIME NOT NULL,
    mode VARCHAR(30) NOT NULL,
    status VARCHAR(50) NOT NULL,
    consultation_fee NUMERIC(10,2) NOT NULL,
    payment_reference_id VARCHAR(100),
    payment_order_id BIGINT,
    payment_status VARCHAR(30),
    cancellation_reason TEXT,
    symptoms_summary TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_availability (
    id BIGSERIAL PRIMARY KEY,
    doctor_id BIGINT NOT NULL,
    day_of_week INTEGER NOT NULL,
    morning_start_time TIME,
    morning_end_time TIME,
    evening_start_time TIME,
    evening_end_time TIME,
    slot_duration_minutes INTEGER NOT NULL,
    is_active BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.health_benefit_usage (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    resident_user_id BIGINT NOT NULL,
    community_allowance NUMERIC(10,2) NOT NULL,
    used_allowance NUMERIC(10,2) NOT NULL,
    cashless_active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_camp (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    title VARCHAR(255) NOT NULL,
    category VARCHAR(50) NOT NULL,
    partner_provider_name VARCHAR(255),
    venue VARCHAR(255) NOT NULL,
    camp_date DATE NOT NULL,
    start_time TIME,
    end_time TIME,
    max_slots INTEGER NOT NULL,
    registered_slots INTEGER NOT NULL,
    is_free BOOLEAN NOT NULL,
    fee_amount NUMERIC(10,2),
    description TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_camp_registration (
    id BIGSERIAL PRIMARY KEY,
    camp_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    patient_id UUID,
    token_number VARCHAR(50) NOT NULL,
    slot_time VARCHAR(50),
    registered_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.health_care_journey (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    care_journey_uuid UUID NOT NULL,
    patient_id UUID NOT NULL,
    appointment_uuid UUID,
    resident_user_id BIGINT NOT NULL,
    current_stage VARCHAR(40) NOT NULL,
    appointment_booked_at TIMESTAMP,
    consultation_completed_at TIMESTAMP,
    prescription_issued_at TIMESTAMP,
    lab_test_ordered_at TIMESTAMP,
    results_ready_at TIMESTAMP,
    follow_up_scheduled_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_clinic (
    id BIGSERIAL PRIMARY KEY,
    provider_id BIGINT NOT NULL,
    clinic_name VARCHAR(255) NOT NULL,
    address_line1 VARCHAR(255) NOT NULL,
    address_line2 VARCHAR(255),
    city VARCHAR(100),
    pincode VARCHAR(20),
    latitude NUMERIC(10,7),
    longitude NUMERIC(10,7),
    primary_phone VARCHAR(50) NOT NULL,
    emergency_phone VARCHAR(50),
    is_within_community_premises BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.health_doctor (
    id BIGSERIAL PRIMARY KEY,
    provider_id BIGINT NOT NULL,
    provider VARCHAR(255),
    app_user_id BIGINT,
    primary_specialty_id BIGINT NOT NULL,
    primary_specialty_id BIGINT,
    gender VARCHAR(20),
    experience_years INTEGER NOT NULL,
    consultation_fee NUMERIC(10,2) NOT NULL,
    follow_up_fee NUMERIC(10,2) NOT NULL,
    follow_up_validity_days INTEGER NOT NULL,
    allows_in_person BOOLEAN NOT NULL,
    allows_video BOOLEAN NOT NULL,
    allows_phone BOOLEAN NOT NULL,
    allows_home_visit BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_emergency_callback (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    callback_uuid UUID NOT NULL,
    resident_user_id BIGINT NOT NULL,
    caller_name VARCHAR(120),
    caller_phone VARCHAR(20) NOT NULL,
    emergency_description VARCHAR(1000),
    address VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    assigned_agent_name VARCHAR(100),
    resolved_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_ipd_admission (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    admission_uuid UUID NOT NULL,
    resident_user_id BIGINT NOT NULL,
    patient_id UUID,
    patient_name VARCHAR(120),
    hospital_name VARCHAR(200),
    department VARCHAR(100),
    admission_reason VARCHAR(1000),
    ward_type VARCHAR(20),
    status VARCHAR(20) NOT NULL,
    expected_admission_date DATE,
    actual_admission_date DATE,
    discharge_date DATE,
    bed_number VARCHAR(20),
    attending_doctor_name VARCHAR(120),
    contact_phone VARCHAR(20),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_lab_home_collection (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    booking_uuid UUID NOT NULL,
    resident_user_id BIGINT NOT NULL,
    patient_id UUID NOT NULL,
    package_id VARCHAR(80),
    package_name VARCHAR(200),
    collection_date VARCHAR(20),
    collection_slot VARCHAR(50),
    address TEXT,
    special_instructions TEXT,
    phlebotomist_name VARCHAR(150),
    status VARCHAR(30) NOT NULL,
    report_url TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_medical_record (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    patient_id UUID NOT NULL,
    doctor_id BIGINT,
    record_type VARCHAR(50) NOT NULL,
    title VARCHAR(255) NOT NULL,
    record_date DATE NOT NULL,
    clinical_notes TEXT,
    document_file_url VARCHAR(1000),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_medicine_order (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    order_uuid UUID NOT NULL,
    resident_user_id BIGINT NOT NULL,
    patient_id UUID,
    delivery_slot VARCHAR(80),
    delivery_address TEXT,
    total NUMERIC(10,2),
    status VARCHAR(30) NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_medicine_order_item (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    medicine_id VARCHAR(80),
    medicine_name VARCHAR(200),
    quantity INTEGER NOT NULL,
    unit_price NUMERIC(10,2)
);

CREATE TABLE IF NOT EXISTS manacommunity.health_patient (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    patient_uuid UUID NOT NULL,
    resident_user_id BIGINT NOT NULL,
    full_name VARCHAR(150) NOT NULL,
    relationship VARCHAR(50) NOT NULL,
    date_of_birth DATE,
    gender VARCHAR(20),
    blood_group VARCHAR(10),
    phone_number VARCHAR(50),
    emergency_contact_phone VARCHAR(50),
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_patient_consent (
    id BIGSERIAL PRIMARY KEY,
    patient_id UUID NOT NULL,
    provider_id BIGINT NOT NULL,
    doctor_id BIGINT,
    valid_until TIMESTAMP,
    is_active BOOLEAN NOT NULL,
    granted_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.health_provider (
    id BIGSERIAL PRIMARY KEY,
    tenant_id BIGINT NOT NULL,
    provider_uuid UUID NOT NULL,
    category VARCHAR(50) NOT NULL,
    name VARCHAR(255) NOT NULL,
    brand_name VARCHAR(255),
    display_title VARCHAR(255),
    primary_phone VARCHAR(50) NOT NULL,
    emergency_phone VARCHAR(50),
    official_email VARCHAR(255),
    website_url VARCHAR(500),
    bio_summary TEXT,
    logo_file_url VARCHAR(1000),
    is_active BOOLEAN NOT NULL,
    is_verified BOOLEAN NOT NULL,
    trust_score NUMERIC(3,2),
    community_consultations_count INTEGER NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.health_qualification (
    id BIGSERIAL PRIMARY KEY,
    doctor_id BIGINT NOT NULL,
    degree_name VARCHAR(150) NOT NULL,
    institution_name VARCHAR(255) NOT NULL,
    year_of_completion INTEGER,
    country VARCHAR(100),
    verified BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.health_registration (
    id BIGSERIAL PRIMARY KEY,
    doctor_id BIGINT NOT NULL,
    registration_number VARCHAR(100) NOT NULL,
    council_name VARCHAR(255) NOT NULL,
    issue_year INTEGER,
    expiry_date DATE,
    status VARCHAR(50) NOT NULL,
    verification_doc_url VARCHAR(1000),
    verified_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.health_specialty (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(100) NOT NULL,
    display_name VARCHAR(200) NOT NULL,
    category VARCHAR(50) NOT NULL,
    description TEXT,
    icon_name VARCHAR(100),
    sort_order INTEGER,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.ambulance_booking (
    id BIGSERIAL PRIMARY KEY,
    booking_uuid VARCHAR(36) NOT NULL,
    user_id BIGINT NOT NULL,
    incident_id BIGINT,
    status VARCHAR(20),
    pickup_address VARCHAR(255),
    destination_address VARCHAR(255),
    patient_name VARCHAR(255),
    patient_phone VARCHAR(255),
    emergency_description VARCHAR(255),
    vehicle_number VARCHAR(255),
    driver_name VARCHAR(255),
    driver_phone VARCHAR(255),
    estimated_arrival_minutes INTEGER,
    requested_at TIMESTAMP,
    confirmed_at TIMESTAMP,
    dispatched_at TIMESTAMP,
    arrived_at TIMESTAMP,
    completed_at TIMESTAMP,
    notes VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS manacommunity.community_responder (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    is_active BOOLEAN,
    availability_status VARCHAR(20),
    skills text,
    certifications text,
    phone_number VARCHAR(255),
    total_response_count INTEGER,
    last_ping_at TIMESTAMP,
    registered_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.emergency_contact (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    name VARCHAR(255) NOT NULL,
    phone VARCHAR(255) NOT NULL,
    email VARCHAR(255),
    relationship VARCHAR(20),
    priority INTEGER NOT NULL,
    notify_on_sos BOOLEAN,
    notify_on_alert BOOLEAN,
    consent_given BOOLEAN,
    consent_given_at TIMESTAMP,
    is_active BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.emergency_incident (
    id BIGSERIAL PRIMARY KEY,
    incident_uuid VARCHAR(255) NOT NULL,
    user_id BIGINT NOT NULL,
    severity VARCHAR(40) NOT NULL,
    status VARCHAR(20) NOT NULL,
    latitude NUMERIC(9,6),
    longitude NUMERIC(9,6),
    location_address VARCHAR(300),
    description text,
    trigger_type VARCHAR(30),
    triggered_at TIMESTAMP,
    acknowledged_at TIMESTAMP,
    resolved_at TIMESTAMP,
    notes text,
    alerts_sent INTEGER,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.emergency_notification (
    id BIGSERIAL PRIMARY KEY,
    incident_id BIGINT NOT NULL,
    recipient_user_id BIGINT,
    recipient_phone VARCHAR(20),
    recipient_name VARCHAR(150),
    channel VARCHAR(20),
    status VARCHAR(20),
    message text,
    sent_at TIMESTAMP,
    delivered_at TIMESTAMP,
    acknowledged_at TIMESTAMP,
    failure_reason VARCHAR(300),
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.health_data_consent (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    provider VARCHAR(40) NOT NULL,
    data_scope VARCHAR(32) NOT NULL,
    consent_version VARCHAR(40) NOT NULL,
    granted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS manacommunity.health_observation (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    provider VARCHAR(40) NOT NULL,
    source_record_id VARCHAR(160) NOT NULL,
    source_app VARCHAR(160),
    observation_type VARCHAR(32) NOT NULL,
    numeric_value NUMERIC(20,6),
    unit VARCHAR(32),
    started_at TIMESTAMP WITH TIME ZONE NOT NULL,
    ended_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS manacommunity.health_profile (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    blood_group VARCHAR(20),
    allergies text,
    medical_conditions text,
    emergency_notes text,
    height_cm INTEGER,
    weight_kg INTEGER,
    date_of_birth DATE,
    organ_donor_consent BOOLEAN,
    medical_id_number VARCHAR(255),
    physician_name VARCHAR(255),
    physician_phone VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.wearable_device (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    device_type VARCHAR(40) NOT NULL,
    device_identifier VARCHAR(120) NOT NULL,
    device_name VARCHAR(80),
    firmware_version VARCHAR(20),
    is_active BOOLEAN,
    last_sync_at TIMESTAMP,
    registered_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.wearable_health_event (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    device_id BIGINT,
    event_type VARCHAR(40) NOT NULL,
    heart_rate_bpm INTEGER,
    spo2_percent NUMERIC(5,2),
    latitude NUMERIC(9,6),
    longitude NUMERIC(9,6),
    raw_data text,
    sos_triggered BOOLEAN,
    linked_incident_id BIGINT,
    event_at TIMESTAMP NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS escalation_rules (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    category VARCHAR(40) NOT NULL,
    escalation_level INTEGER NOT NULL,
    escalate_after_minutes INTEGER NOT NULL,
    escalate_to_role VARCHAR(40) NOT NULL,
    pause_during_off_hours BOOLEAN NOT NULL,
    off_hours_start INTEGER,
    off_hours_end INTEGER,
    active BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS helpdesk_tickets (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    flat_no VARCHAR(20),
    tower VARCHAR(20),
    title VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    category VARCHAR(40) NOT NULL,
    priority VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    escalation_level INTEGER NOT NULL,
    sla_minutes INTEGER NOT NULL,
    sla_deadline TIMESTAMP WITH TIME ZONE,
    sla_paused BOOLEAN NOT NULL,
    sla_elapsed_minutes INTEGER NOT NULL,
    sla_pause_start TIMESTAMP WITH TIME ZONE,
    parent_incident_id BIGINT,
    is_parent_incident BOOLEAN NOT NULL,
    child_count INTEGER NOT NULL,
    assigned_technician_id BIGINT,
    resolved_at TIMESTAMP WITH TIME ZONE,
    resolution_notes VARCHAR(1000),
    attachment_urls TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS technicians (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    phone VARCHAR(15),
    primary_skill VARCHAR(40) NOT NULL,
    secondary_skills VARCHAR(200),
    current_tower VARCHAR(20),
    shift_start TIME NOT NULL,
    shift_end TIME NOT NULL,
    active_ticket_count INTEGER NOT NULL,
    max_concurrent_tickets INTEGER NOT NULL,
    is_available BOOLEAN NOT NULL,
    active BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS helpdesk_ticket (
    id BIGSERIAL PRIMARY KEY,
    ticket_number VARCHAR(15) NOT NULL,
    subject VARCHAR(200) NOT NULL,
    description VARCHAR(3000) NOT NULL,
    category VARCHAR(30) NOT NULL,
    priority VARCHAR(10) NOT NULL,
    status VARCHAR(20) NOT NULL,
    admin_remarks VARCHAR(2000),
    raised_by BIGINT NOT NULL,
    assigned_to BIGINT,
    community_id BIGINT NOT NULL,
    sla_due_at TIMESTAMP,
    is_escalated BOOLEAN NOT NULL,
    escalated_at TIMESTAMP,
    escalation_level INTEGER NOT NULL,
    satisfaction_rating INTEGER,
    feedback_remarks VARCHAR(1000),
    resident_signoff BOOLEAN NOT NULL,
    resident_signoff_at TIMESTAMP,
    attachments VARCHAR(2000),
    resolved_at TIMESTAMP,
    ai_classification_json TEXT,
    urgency_score INTEGER NOT NULL,
    sla_status VARCHAR(20) NOT NULL,
    resolution_notes TEXT,
    resolution_proof_url VARCHAR(1000),
    resolution_code VARCHAR(10),
    reopen_count INTEGER NOT NULL,
    last_escalated_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS helpdesk_ticket_comment (
    id BIGSERIAL PRIMARY KEY,
    message VARCHAR(2000) NOT NULL,
    ticket_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS helpdesk_sla_rule (
    id BIGSERIAL PRIMARY KEY,
    category VARCHAR(30) NOT NULL,
    priority VARCHAR(10) NOT NULL,
    resolution_time_hours INTEGER NOT NULL,
    escalation_level1_hours INTEGER NOT NULL,
    escalation_level2_hours INTEGER NOT NULL,
    community_id BIGINT,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS tower_distances (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    tower_a VARCHAR(20) NOT NULL,
    tower_b VARCHAR(20) NOT NULL,
    walk_minutes INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS home_service_chat_messages (
    id VARCHAR(64) PRIMARY KEY,
    booking_id VARCHAR(64),
    worker_id VARCHAR(64) NOT NULL,
    resident_user_id VARCHAR(64) NOT NULL,
    sender_type VARCHAR(20) NOT NULL,
    sender_name VARCHAR(150),
    message_text TEXT NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS gate_pass_scan_logs (
    id VARCHAR(64) PRIMARY KEY,
    gate_pass_id VARCHAR(64) NOT NULL,
    worker_id VARCHAR(64) NOT NULL,
    scan_type VARCHAR(20) NOT NULL,
    gate_name VARCHAR(50),
    guard_user_id VARCHAR(64),
    guard_name VARCHAR(150),
    scan_time TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS service_attendance_logs (
    id VARCHAR(64) PRIMARY KEY,
    booking_id VARCHAR(64) NOT NULL,
    worker_id VARCHAR(64) NOT NULL,
    resident_user_id VARCHAR(64) NOT NULL,
    service_date DATE NOT NULL,
    status VARCHAR(30) NOT NULL,
    in_time TIME,
    out_time TIME,
    marked_by VARCHAR(30) NOT NULL,
    verification_pin VARCHAR(10),
    notes TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS home_service_bookings (
    id VARCHAR(64) PRIMARY KEY,
    community_id VARCHAR(64) NOT NULL,
    resident_user_id VARCHAR(64) NOT NULL,
    flat_id VARCHAR(64),
    tower VARCHAR(50),
    flat_number VARCHAR(50) NOT NULL,
    worker_id VARCHAR(64) NOT NULL,
    category_id VARCHAR(64) NOT NULL,
    booking_type VARCHAR(30) NOT NULL,
    pricing_model VARCHAR(30) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE,
    recurring_days VARCHAR(200),
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    price NUMERIC(10,2) NOT NULL,
    status VARCHAR(30) NOT NULL,
    cancellation_reason TEXT,
    notes TEXT,
    completion_otp VARCHAR(6),
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS home_service_categories (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    code VARCHAR(50) NOT NULL,
    description TEXT,
    icon VARCHAR(20),
    supports_recurring BOOLEAN,
    supports_monthly BOOLEAN,
    supports_daily BOOLEAN,
    supports_hourly BOOLEAN,
    is_active BOOLEAN,
    display_order INTEGER,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS service_packages (
    id VARCHAR(64) PRIMARY KEY,
    community_id VARCHAR(64) NOT NULL,
    title VARCHAR(150) NOT NULL,
    description TEXT,
    category_ids VARCHAR(255),
    category_names VARCHAR(255),
    duration_months INTEGER,
    original_price NUMERIC(10,2),
    discounted_price NUMERIC(10,2) NOT NULL,
    is_popular BOOLEAN,
    is_active BOOLEAN,
    features_included TEXT,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS home_service_reports (
    id VARCHAR(64) PRIMARY KEY,
    community_id VARCHAR(64) NOT NULL,
    worker_id VARCHAR(64) NOT NULL,
    worker_name VARCHAR(150),
    reporter_user_id VARCHAR(64) NOT NULL,
    reporter_name VARCHAR(150),
    flat_number VARCHAR(50),
    category VARCHAR(30) NOT NULL,
    severity VARCHAR(20) NOT NULL,
    description TEXT NOT NULL,
    status VARCHAR(30) NOT NULL,
    admin_action_notes TEXT,
    resolved_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS home_service_requirements (
    id VARCHAR(64) PRIMARY KEY,
    community_id VARCHAR(64) NOT NULL,
    resident_user_id VARCHAR(64) NOT NULL,
    resident_name VARCHAR(150),
    flat_number VARCHAR(50) NOT NULL,
    tower VARCHAR(50),
    category_id VARCHAR(64) NOT NULL,
    category_name VARCHAR(100),
    frequency VARCHAR(30),
    preferred_days VARCHAR(200),
    start_date DATE,
    preferred_start_time TIME,
    preferred_end_time TIME,
    budget_min NUMERIC(10,2),
    budget_max NUMERIC(10,2),
    description TEXT,
    status VARCHAR(30) NOT NULL,
    responses_count INTEGER,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS home_service_reviews (
    id VARCHAR(64) PRIMARY KEY,
    booking_id VARCHAR(64),
    reviewer_user_id VARCHAR(64) NOT NULL,
    reviewer_name VARCHAR(150),
    reviewer_flat_info VARCHAR(100),
    reviewee_worker_id VARCHAR(64) NOT NULL,
    rating NUMERIC(3,2) NOT NULL,
    work_quality INTEGER,
    punctuality INTEGER,
    behaviour INTEGER,
    reliability INTEGER,
    review_comment TEXT,
    is_verified_resident BOOLEAN,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS home_service_workers (
    id VARCHAR(64) PRIMARY KEY,
    community_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64),
    vms_vendor_id BIGINT,
    worker_type VARCHAR(30) NOT NULL,
    agency_name VARCHAR(150),
    display_name VARCHAR(150) NOT NULL,
    primary_phone VARCHAR(20) NOT NULL,
    alternate_phone VARCHAR(20),
    profile_photo_url VARCHAR(255),
    id_proof_type VARCHAR(50),
    id_proof_number VARCHAR(100),
    id_proof_document_url VARCHAR(255),
    verification_status VARCHAR(30) NOT NULL,
    police_verified BOOLEAN,
    community_verified BOOLEAN,
    security_verified BOOLEAN,
    rating NUMERIC(3,2),
    total_reviews INTEGER,
    experience_years INTEGER,
    languages VARCHAR(250),
    emergency_contact_name VARCHAR(100),
    emergency_contact_phone VARCHAR(20),
    is_active BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS requirement_worker_responses (
    id VARCHAR(64) PRIMARY KEY,
    request_id VARCHAR(64) NOT NULL,
    worker_id VARCHAR(64) NOT NULL,
    worker_name VARCHAR(150),
    worker_phone VARCHAR(20),
    proposed_price NUMERIC(10,2) NOT NULL,
    message TEXT,
    status VARCHAR(30) NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS worker_availability_slots (
    id VARCHAR(64) PRIMARY KEY,
    worker_id VARCHAR(64) NOT NULL,
    day_of_week VARCHAR(20) NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    is_booked BOOLEAN,
    max_concurrent_bookings INTEGER,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS worker_flat_assignments (
    id VARCHAR(64) PRIMARY KEY,
    worker_id VARCHAR(64) NOT NULL,
    community_id VARCHAR(64) NOT NULL,
    flat_id VARCHAR(64),
    flat_number VARCHAR(50) NOT NULL,
    tower VARCHAR(50),
    resident_user_id VARCHAR(64),
    resident_name VARCHAR(150),
    service_category_id VARCHAR(64),
    schedule_summary VARCHAR(255),
    start_date DATE,
    is_active BOOLEAN,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS worker_gate_pass_records (
    id VARCHAR(64) PRIMARY KEY,
    worker_id VARCHAR(64) NOT NULL,
    community_id VARCHAR(64) NOT NULL,
    valid_from DATE NOT NULL,
    valid_to DATE NOT NULL,
    qr_token_hash VARCHAR(255) NOT NULL,
    status VARCHAR(30) NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS worker_service_skills (
    id VARCHAR(64) PRIMARY KEY,
    worker_id VARCHAR(64) NOT NULL,
    category_id VARCHAR(64) NOT NULL,
    is_primary BOOLEAN,
    experience_years INTEGER,
    base_price_monthly NUMERIC(10,2),
    base_price_per_day NUMERIC(10,2),
    base_price_per_visit NUMERIC(10,2),
    base_price_per_hour NUMERIC(10,2),
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS domestic_staff (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    phone VARCHAR(20),
    role VARCHAR(20) NOT NULL,
    shift_time VARCHAR(50),
    working_towers VARCHAR(200),
    monthly_salary NUMERIC(19,4),
    verified BOOLEAN NOT NULL,
    police_verified BOOLEAN NOT NULL,
    aadhaar_on_file BOOLEAN NOT NULL,
    rating DOUBLE PRECISION NOT NULL,
    review_count INTEGER NOT NULL,
    experience VARCHAR(50),
    status VARCHAR(20) NOT NULL,
    photo_url VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS service_package (
    id BIGSERIAL PRIMARY KEY,
    staff_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    flat_number VARCHAR(20),
    monthly_salary NUMERIC(19,4),
    payment_status VARCHAR(20) NOT NULL,
    last_paid_date DATE,
    next_due_date DATE,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS staff_attendance (
    id BIGSERIAL PRIMARY KEY,
    staff_id BIGINT NOT NULL,
    date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    check_in_time TIME,
    check_out_time TIME,
    check_in_gate VARCHAR(100),
    check_out_gate VARCHAR(100),
    marked_by BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS staff_job_post (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    posted_by BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    role VARCHAR(20) NOT NULL,
    description VARCHAR(1000),
    salary_range VARCHAR(50),
    shift_preference VARCHAR(50),
    status VARCHAR(20) NOT NULL,
    applicant_count INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS barrier_validation_cache (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    credential_type VARCHAR(20) NOT NULL,
    credential_value VARCHAR(100) NOT NULL,
    resident_name VARCHAR(100),
    flat_no VARCHAR(20),
    action VARCHAR(20) NOT NULL,
    valid_until TIMESTAMP WITH TIME ZONE NOT NULL,
    synced_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS device_heartbeat_logs (
    id BIGSERIAL PRIMARY KEY,
    device_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL,
    latency_ms INTEGER,
    cpu_usage_pct INTEGER,
    memory_usage_pct INTEGER,
    uptime_seconds BIGINT,
    firmware_version VARCHAR(50),
    signal_strength INTEGER
);

CREATE TABLE IF NOT EXISTS edge_gateway_devices (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    serial_number VARCHAR(80) NOT NULL,
    device_type VARCHAR(40) NOT NULL,
    location VARCHAR(200) NOT NULL,
    vendor VARCHAR(100),
    firmware_version VARCHAR(50),
    ip_address VARCHAR(50),
    is_online BOOLEAN NOT NULL,
    last_heartbeat_at TIMESTAMP WITH TIME ZONE,
    heartbeat_interval_seconds INTEGER NOT NULL,
    consecutive_misses INTEGER NOT NULL,
    offline_since TIMESTAMP WITH TIME ZONE,
    region_tag VARCHAR(60),
    isp_provider VARCHAR(60),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS prepaid_meter_accounts (
    id BIGSERIAL PRIMARY KEY,
    meter_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    unit_number VARCHAR(50),
    balance NUMERIC(14,4) NOT NULL,
    low_balance_threshold NUMERIC(10,2) NOT NULL,
    rate_per_unit NUMERIC(10,4) NOT NULL,
    dg_rate_per_unit NUMERIC(10,4) NOT NULL,
    active_tariff_source VARCHAR(20) NOT NULL,
    last_deduction_at TIMESTAMP WITH TIME ZONE,
    last_sequence_number BIGINT NOT NULL,
    total_consumed NUMERIC(14,4) NOT NULL,
    low_balance_alert_sent BOOLEAN NOT NULL,
    is_disconnected BOOLEAN NOT NULL,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT
);

CREATE TABLE IF NOT EXISTS meter_billing_cycle_summaries (
    id BIGSERIAL PRIMARY KEY,
    meter_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    unit_number VARCHAR(50) NOT NULL,
    meter_type VARCHAR(50) NOT NULL,
    billing_month VARCHAR(10) NOT NULL,
    start_reading NUMERIC(14,4) NOT NULL,
    end_reading NUMERIC(14,4) NOT NULL,
    total_units_consumed NUMERIC(14,4) NOT NULL,
    slab_amount NUMERIC(12,2) NOT NULL,
    cfbos_invoice_id BIGINT,
    billing_status VARCHAR(50) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS meter_telemetry_readings (
    id BIGSERIAL PRIMARY KEY,
    meter_id BIGINT NOT NULL,
    timestamp TIMESTAMP NOT NULL,
    raw_pulse_count BIGINT NOT NULL,
    cumulative_consumption NUMERIC(14,4) NOT NULL,
    delta_consumption NUMERIC(14,4) NOT NULL,
    instantaneous_flow NUMERIC(10,4),
    voltage NUMERIC(8,2),
    current NUMERIC(8,2),
    power_factor NUMERIC(4,2),
    tamper_flag BOOLEAN NOT NULL,
    signal_rssi INTEGER,
    raw_payload_json TEXT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS smart_meters (
    id BIGSERIAL PRIMARY KEY,
    meter_serial_number VARCHAR(100) NOT NULL,
    meter_type VARCHAR(50) NOT NULL,
    community_id BIGINT NOT NULL,
    unit_id BIGINT,
    unit_number VARCHAR(50),
    block_name VARCHAR(50),
    protocol VARCHAR(50) NOT NULL,
    ip_address VARCHAR(50),
    mqtt_topic VARCHAR(200),
    pulse_multiplier NUMERIC(10,4) NOT NULL,
    last_reading NUMERIC(14,4) NOT NULL,
    last_pulse_count BIGINT NOT NULL,
    last_telemetry_time TIMESTAMP,
    status VARCHAR(50) NOT NULL,
    battery_level INTEGER,
    leak_detected BOOLEAN NOT NULL,
    installed_at TIMESTAMP NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS job (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    company VARCHAR(200),
    description VARCHAR(3000),
    location VARCHAR(200),
    job_type VARCHAR(30),
    salary VARCHAR(100),
    is_referral BOOLEAN,
    contact_email VARCHAR(200),
    status VARCHAR(20),
    posted_by BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS job_application (
    id BIGSERIAL PRIMARY KEY,
    job_id BIGINT NOT NULL,
    applicant_id BIGINT NOT NULL,
    cover_note VARCHAR(2000),
    resume_url VARCHAR(500),
    applied_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS localization.ota_translation_bundles (
    bundle_id UUID PRIMARY KEY,
    locale VARCHAR(15) NOT NULL,
    namespace VARCHAR(60) NOT NULL,
    version_hash VARCHAR(64) NOT NULL,
    direction VARCHAR(3) NOT NULL,
    font_family VARCHAR(80) NOT NULL,
    line_height_multiplier DOUBLE PRECISION NOT NULL,
    audio_pack_url VARCHAR(1000),
    active BOOLEAN NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS localization.tts_audio_cache (
    cache_key VARCHAR(64) PRIMARY KEY,
    locale VARCHAR(15) NOT NULL,
    voice_id VARCHAR(80) NOT NULL,
    normalized_text TEXT NOT NULL,
    audio_url VARCHAR(1000) NOT NULL,
    codec VARCHAR(20) NOT NULL,
    duration_ms INTEGER NOT NULL,
    size_bytes INTEGER NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS localization.voice_gate_entries (
    entry_id UUID PRIMARY KEY,
    society_id BIGINT NOT NULL,
    guard_user_id VARCHAR(100) NOT NULL,
    flat_number VARCHAR(40) NOT NULL,
    guard_locale VARCHAR(15) NOT NULL,
    resident_locale VARCHAR(15) NOT NULL,
    audio_url VARCHAR(1000) NOT NULL,
    audio_codec VARCHAR(30) NOT NULL,
    duration_ms INTEGER NOT NULL,
    audio_size_bytes INTEGER NOT NULL,
    transcript_raw TEXT,
    transcript_translated TEXT,
    detected_visitor_name VARCHAR(150),
    detected_org_name VARCHAR(150),
    entity_confidence DOUBLE PRECISION,
    status VARCHAR(30) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    transcribed_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS manacommunity.market_cluster_listing (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    seller_user_id BIGINT NOT NULL,
    title VARCHAR(150) NOT NULL,
    description TEXT NOT NULL,
    category VARCHAR(40) NOT NULL,
    price NUMERIC(10,2) NOT NULL,
    visibility_scope VARCHAR(20) NOT NULL,
    latitude NUMERIC(10,7) NOT NULL,
    longitude NUMERIC(10,7) NOT NULL,
    s2_cell_id_l13 VARCHAR(16) NOT NULL,
    seller_trust_score NUMERIC(3,2) NOT NULL,
    is_seller_verified_resident BOOLEAN NOT NULL,
    moderation_status VARCHAR(20) NOT NULL,
    fraud_risk_score NUMERIC(3,2),
    report_count INTEGER NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    action VARCHAR(50) NOT NULL,
    target_entity VARCHAR(50) NOT NULL,
    target_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    community_id BIGINT,
    details VARCHAR(1000),
    ip_address VARCHAR(45),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_carts (
    id BIGSERIAL PRIMARY KEY,
    "user" VARCHAR(255),
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_cart_items (
    id BIGSERIAL PRIMARY KEY,
    cart_id BIGINT NOT NULL,
    listing_id BIGINT NOT NULL,
    quantity INTEGER NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_coupons (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(30) NOT NULL,
    description VARCHAR(100) NOT NULL,
    discount_type VARCHAR(20) NOT NULL,
    discount_value NUMERIC(10,2) NOT NULL,
    min_order_amount NUMERIC(10,2),
    max_discount_amount NUMERIC(10,2),
    valid_from TIMESTAMP NOT NULL,
    valid_to TIMESTAMP NOT NULL,
    usage_limit INTEGER,
    times_used INTEGER,
    active BOOLEAN,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_data_deletion_requests (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    reason VARCHAR(500) NOT NULL,
    status VARCHAR(20) NOT NULL,
    processed_at TIMESTAMP,
    processed_by_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_disputes (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    raised_by_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    reason VARCHAR(100) NOT NULL,
    description VARCHAR(2000),
    status VARCHAR(20) NOT NULL,
    resolution_notes VARCHAR(2000),
    resolved_by_id BIGINT,
    resolved_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_donations (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    description VARCHAR(2000),
    category VARCHAR(50) NOT NULL,
    condition VARCHAR(20) NOT NULL,
    image_url VARCHAR(500),
    sharing_mode VARCHAR(30),
    barter_preferred_item VARCHAR(200),
    status VARCHAR(20) NOT NULL,
    donor_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    claimed_by_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_group_orders (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    description VARCHAR(2000),
    category VARCHAR(50) NOT NULL,
    base_price NUMERIC(12,2) NOT NULL,
    target_quantity INTEGER NOT NULL,
    current_quantity INTEGER NOT NULL,
    current_price NUMERIC(12,2) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    status VARCHAR(20) NOT NULL,
    organizer_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_group_order_participants (
    id BIGSERIAL PRIMARY KEY,
    group_order_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    quantity INTEGER NOT NULL,
    locked_price NUMERIC(12,2) NOT NULL,
    total_paid NUMERIC(12,2) NOT NULL,
    payment_status VARCHAR(20) NOT NULL,
    joined_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_group_order_tiers (
    id BIGSERIAL PRIMARY KEY,
    group_order_id BIGINT NOT NULL,
    min_quantity INTEGER NOT NULL,
    discounted_price NUMERIC(12,2) NOT NULL,
    discount_percent NUMERIC(5,2)
);

CREATE TABLE IF NOT EXISTS marketplace_handover_passes (
    id BIGSERIAL PRIMARY KEY,
    "order" VARCHAR(255),
    pass_qr_code VARCHAR(100) NOT NULL,
    otp_pin_hash VARCHAR(255) NOT NULL,
    status VARCHAR(20) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    verified_at TIMESTAMP,
    verified_by_guard_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_listings (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    description VARCHAR(2000),
    price NUMERIC(12,2) NOT NULL,
    price_unit VARCHAR(20),
    category VARCHAR(50) NOT NULL,
    condition VARCHAR(20),
    warranty VARCHAR(100),
    status VARCHAR(20) NOT NULL,
    available_quantity INTEGER,
    transaction_mode VARCHAR(30),
    visibility VARCHAR(20),
    location VARCHAR(100),
    seller_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS marketplace_listing_categories (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(60) NOT NULL,
    slug VARCHAR(60) NOT NULL,
    icon VARCHAR(60),
    parent_id BIGINT,
    sort_order INTEGER,
    active BOOLEAN,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_listing_images (
    id BIGSERIAL PRIMARY KEY,
    listing_id BIGINT NOT NULL,
    url VARCHAR(500) NOT NULL,
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_lost_and_found (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    description VARCHAR(2000),
    type VARCHAR(10) NOT NULL,
    category VARCHAR(50),
    image_url VARCHAR(500),
    location VARCHAR(200),
    date_occurred DATE,
    status VARCHAR(20) NOT NULL,
    claim_verification_pin VARCHAR(10),
    reporter_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    claimed_by_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_offers (
    id BIGSERIAL PRIMARY KEY,
    listing_id BIGINT NOT NULL,
    buyer_id BIGINT NOT NULL,
    seller_id BIGINT NOT NULL,
    original_price NUMERIC(12,2) NOT NULL,
    offered_price NUMERIC(12,2) NOT NULL,
    counter_price NUMERIC(12,2),
    status VARCHAR(20) NOT NULL,
    message VARCHAR(500),
    counter_message VARCHAR(500),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_orders (
    id BIGSERIAL PRIMARY KEY,
    order_number VARCHAR(40) NOT NULL,
    buyer_id BIGINT NOT NULL,
    seller_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    subtotal_amount NUMERIC(12,2) NOT NULL,
    discount_amount NUMERIC(12,2),
    delivery_fee NUMERIC(12,2),
    total_amount NUMERIC(12,2) NOT NULL,
    coupon_code VARCHAR(30),
    payment_method VARCHAR(30),
    payment_status VARCHAR(20),
    delivery_mode VARCHAR(30),
    delivery_address VARCHAR(250),
    notes VARCHAR(500),
    handover_pass VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS marketplace_order_items (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    listing_id BIGINT NOT NULL,
    quantity INTEGER NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    total_price NUMERIC(12,2) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_order_status_history (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    previous_status VARCHAR(20),
    new_status VARCHAR(20) NOT NULL,
    note VARCHAR(500),
    changed_by_user_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_product_requests (
    id BIGSERIAL PRIMARY KEY,
    request_title VARCHAR(150) NOT NULL,
    description VARCHAR(2000),
    category VARCHAR(50) NOT NULL,
    target_budget NUMERIC(12,2),
    needed_by_date DATE,
    urgency VARCHAR(20),
    status VARCHAR(20) NOT NULL,
    requester_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_reports (
    id BIGSERIAL PRIMARY KEY,
    listing_id BIGINT NOT NULL,
    reporter_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    reason VARCHAR(100) NOT NULL,
    details VARCHAR(1000),
    status VARCHAR(20) NOT NULL,
    action_taken VARCHAR(500),
    moderated_by_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_request_offers (
    id BIGSERIAL PRIMARY KEY,
    request_id BIGINT NOT NULL,
    seller_id BIGINT NOT NULL,
    listing_id BIGINT,
    offered_price NUMERIC(12,2) NOT NULL,
    message VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_reviews (
    id BIGSERIAL PRIMARY KEY,
    listing_id BIGINT NOT NULL,
    reviewer_id BIGINT NOT NULL,
    rating INTEGER NOT NULL,
    comment VARCHAR(1000),
    seller_reply VARCHAR(1000),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS marketplace_wishlists (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    listing_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.media_objects (
    id BIGSERIAL PRIMARY KEY,
    external_id UUID NOT NULL,
    module VARCHAR(50) NOT NULL,
    module_id VARCHAR(100) NOT NULL,
    community_id BIGINT NOT NULL,
    sub_context VARCHAR(100),
    original_file_name VARCHAR(512) NOT NULL,
    stored_file_name VARCHAR(512) NOT NULL,
    mime_type VARCHAR(128) NOT NULL,
    extension VARCHAR(20) NOT NULL,
    file_size BIGINT NOT NULL,
    media_type VARCHAR(20) NOT NULL,
    bucket_name VARCHAR(255) NOT NULL,
    s3_key VARCHAR(1024) NOT NULL,
    thumbnail_key VARCHAR(1024),
    compressed_key VARCHAR(1024),
    medium_key VARCHAR(1024),
    width INTEGER,
    height INTEGER,
    duration_seconds INTEGER,
    status VARCHAR(30) NOT NULL,
    processing_status VARCHAR(30),
    approval_required BOOLEAN NOT NULL,
    approved_by BIGINT,
    approved_at TIMESTAMP WITH TIME ZONE,
    rejection_reason VARCHAR(255),
    uploaded_by BIGINT NOT NULL,
    uploaded_at TIMESTAMP WITH TIME ZONE NOT NULL,
    deleted BOOLEAN NOT NULL,
    deleted_by BIGINT,
    deleted_at TIMESTAMP WITH TIME ZONE,
    caption VARCHAR(255),
    alt_text VARCHAR(512),
    featured BOOLEAN NOT NULL,
    sort_order INTEGER,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.media_upload_sessions (
    id BIGSERIAL PRIMARY KEY,
    session_id UUID NOT NULL,
    module VARCHAR(50) NOT NULL,
    module_id VARCHAR(100) NOT NULL,
    community_id BIGINT NOT NULL,
    sub_context VARCHAR(100),
    uploaded_by BIGINT NOT NULL,
    presigned_key VARCHAR(1024) NOT NULL,
    bucket VARCHAR(255) NOT NULL,
    media_type VARCHAR(20) NOT NULL,
    original_name VARCHAR(512),
    file_size BIGINT,
    mime_type VARCHAR(128),
    status VARCHAR(20) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS consolidated_billing_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    tower_name VARCHAR(255),
    invoice_type VARCHAR(255),
    tower_amount DOUBLE PRECISION,
    federation_levy DOUBLE PRECISION,
    total_amount DOUBLE PRECISION,
    gst_applied BOOLEAN,
    gst_amount DOUBLE PRECISION,
    invoice_merged BOOLEAN,
    payment_split_correct BOOLEAN,
    payment_gateway VARCHAR(255),
    receipt_generated BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS federated_gate_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    source_tower VARCHAR(255),
    destination_tower VARCHAR(255),
    visitor_type VARCHAR(255),
    cross_tower_pass_valid BOOLEAN,
    central_gate_sync BOOLEAN,
    sync_delay_ms INTEGER,
    rfid_recognized_across_towers BOOLEAN,
    anpr_camera_matched BOOLEAN,
    vehicle_number VARCHAR(255),
    boom_barrier_opened BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS shared_amenity_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    amenity_name VARCHAR(255),
    booking_tower VARCHAR(255),
    amenity_tower VARCHAR(255),
    cross_tower_booking_allowed BOOLEAN,
    quota_enforced BOOLEAN,
    tower_quota INTEGER,
    current_bookings INTEGER,
    double_booking_blocked BOOLEAN,
    billing_to_correct_tower BOOLEAN,
    amount_charged DOUBLE PRECISION,
    billing_period VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS device_telemetry (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT,
    device_id VARCHAR(255),
    oem VARCHAR(255),
    model VARCHAR(255),
    os_version VARCHAR(255),
    app_version VARCHAR(255),
    role VARCHAR(50),
    battery_pct INTEGER,
    battery_optimization_exempt BOOLEAN,
    auto_start_enabled BOOLEAN,
    background_restriction_level VARCHAR(255),
    fcm_token_valid BOOLEAN,
    fcm_delivery_channel VARCHAR(255),
    last_fcm_latency_ms BIGINT,
    cold_start_ms BIGINT,
    warm_start_ms BIGINT,
    dex_class_count BIGINT,
    baseline_profile_coverage BIGINT,
    lazy_injection_enabled BOOLEAN,
    avg_frame_process_ms DOUBLE PRECISION,
    qr_scans_per_minute INTEGER,
    auto_torch_calibrated BOOLEAN,
    camera_init_ms DOUBLE PRECISION,
    thermal_throttle_events INTEGER,
    last_heartbeat TIMESTAMP,
    last_wake_up_success TIMESTAMP,
    missed_wake_ups INTEGER,
    total_wake_attempts INTEGER,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS scan_sessions (
    id BIGSERIAL PRIMARY KEY,
    device_id VARCHAR(255),
    guard_id VARCHAR(255),
    gate_id VARCHAR(255),
    total_scans INTEGER,
    successful_scans INTEGER,
    failed_scans INTEGER,
    avg_decode_ms DOUBLE PRECISION,
    p95_decode_ms DOUBLE PRECISION,
    p99_decode_ms DOUBLE PRECISION,
    avg_frame_process_ms DOUBLE PRECISION,
    lighting_condition VARCHAR(50),
    auto_torch_triggered BOOLEAN,
    thermal_throttle_events INTEGER,
    avg_device_temp_c DOUBLE PRECISION,
    peak_device_temp_c DOUBLE PRECISION,
    camera_restarts INTEGER,
    camera_init_ms DOUBLE PRECISION,
    dropped_frames INTEGER,
    processed_frames INTEGER,
    frame_drop_rate DOUBLE PRECISION,
    session_start TIMESTAMP,
    session_end TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS wake_up_audits (
    id BIGSERIAL PRIMARY KEY,
    device_id VARCHAR(255),
    oem VARCHAR(255),
    model VARCHAR(255),
    strategy VARCHAR(50),
    delivery_latency_ms BIGINT,
    wake_successful BOOLEAN,
    failure_reason VARCHAR(255),
    push_priority VARCHAR(50),
    foreground_service_active BOOLEAN,
    voip_push_used BOOLEAN,
    retry_attempts INTEGER,
    sent_at TIMESTAMP,
    delivered_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS access_logs (
    id BIGSERIAL PRIMARY KEY,
    turnstile_id BIGINT NOT NULL,
    user_id BIGINT,
    direction VARCHAR(10) NOT NULL,
    method VARCHAR(20) NOT NULL,
    timestamp TIMESTAMP NOT NULL,
    granted BOOLEAN NOT NULL,
    denial_reason VARCHAR(200),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS asset_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    asset_id BIGINT NOT NULL,
    audited_at TIMESTAMP NOT NULL,
    audited_by VARCHAR(120),
    expected_status VARCHAR(30),
    actual_status VARCHAR(30),
    expected_quantity INTEGER,
    actual_quantity INTEGER,
    variance INTEGER,
    notes VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS audit_log (
    id BIGSERIAL PRIMARY KEY,
    tenant_id VARCHAR(64),
    user_id BIGINT,
    username VARCHAR(100),
    user_role VARCHAR(50),
    action VARCHAR(80) NOT NULL,
    module VARCHAR(50) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    service_name VARCHAR(60),
    endpoint VARCHAR(150),
    location VARCHAR(100),
    entity_name VARCHAR(80),
    entity_id VARCHAR(64),
    old_value text,
    new_value text,
    ip_address VARCHAR(64),
    device_info VARCHAR(120),
    user_agent VARCHAR(255),
    correlation_id VARCHAR(64),
    sequence_number BIGINT,
    prev_hash VARCHAR(64),
    record_hash VARCHAR(64),
    signature VARCHAR(128)
);

CREATE TABLE IF NOT EXISTS billing_run (
    id BIGSERIAL PRIMARY KEY,
    idempotency_key VARCHAR(80) NOT NULL,
    community_id BIGINT NOT NULL,
    billing_month INTEGER NOT NULL,
    billing_year INTEGER NOT NULL,
    run_type VARCHAR(30) NOT NULL,
    status VARCHAR(20) NOT NULL,
    total_flats INTEGER,
    processed_flats INTEGER,
    failed_flats INTEGER,
    total_amount NUMERIC(14,2),
    gst_amount NUMERIC(14,2),
    penalty_amount NUMERIC(14,2),
    last_processed_flat_id BIGINT,
    started_at TIMESTAMP,
    completed_at TIMESTAMP,
    error_log TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS billing_run_line_item (
    id BIGSERIAL PRIMARY KEY,
    billing_run_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    flat_no VARCHAR(20),
    maintenance_amount NUMERIC(12,2) NOT NULL,
    sinking_fund NUMERIC(12,2),
    water_charges NUMERIC(12,2),
    parking_charges NUMERIC(12,2),
    penalty_amount NUMERIC(12,2),
    cgst NUMERIC(12,2),
    sgst NUMERIC(12,2),
    total_amount NUMERIC(12,2) NOT NULL,
    due_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    invoice_id BIGINT,
    processed_at TIMESTAMP,
    error_message VARCHAR(500)
);

CREATE TABLE IF NOT EXISTS budget_allocations (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    financial_year VARCHAR(20) NOT NULL,
    category VARCHAR(40) NOT NULL,
    allocated_amount NUMERIC(14,2) NOT NULL,
    spent_amount NUMERIC(14,2) NOT NULL,
    notes VARCHAR(255),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS bulk_buy_campaigns (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(1000),
    product_name VARCHAR(200) NOT NULL,
    category VARCHAR(30),
    unit VARCHAR(40),
    min_order_quantity INTEGER NOT NULL,
    target_quantity INTEGER,
    current_quantity INTEGER,
    price_tiers VARCHAR(500),
    retail_price NUMERIC(12,2),
    supplier_id BIGINT,
    supplier_name VARCHAR(200),
    deadline_date DATE NOT NULL,
    delivery_date DATE,
    status VARCHAR(20) NOT NULL,
    commitment_count INTEGER,
    community_id BIGINT NOT NULL,
    created_by VARCHAR(120),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS bulk_buy_commitments (
    id BIGSERIAL PRIMARY KEY,
    campaign_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    user_name VARCHAR(120),
    quantity INTEGER NOT NULL,
    price_per_unit NUMERIC(12,2),
    total_amount NUMERIC(14,2),
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS chat_attachment (
    id BIGSERIAL PRIMARY KEY,
    message_id BIGINT NOT NULL,
    file_url TEXT NOT NULL,
    file_name TEXT NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size_bytes BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS community (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT,
    organization_id BIGINT,
    name VARCHAR(100) NOT NULL,
    type VARCHAR(20) NOT NULL,
    city VARCHAR(60),
    state VARCHAR(40),
    area VARCHAR(100),
    subtype VARCHAR(50),
    invite_code VARCHAR(20),
    service_zone_id BIGINT,
    sector_id BIGINT,
    latitude DOUBLE PRECISION,
    longitude DOUBLE PRECISION,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS community_block_config (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    block_name VARCHAR(10) NOT NULL,
    total_floors INTEGER NOT NULL,
    flats_per_floor INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS community_branding (
    id BIGSERIAL PRIMARY KEY,
    community VARCHAR(255),
    logo_url VARCHAR(500),
    primary_color VARCHAR(20) NOT NULL,
    secondary_color VARCHAR(20),
    font_family VARCHAR(120),
    button_style VARCHAR(40),
    banner_url VARCHAR(500),
    facebook_url VARCHAR(500),
    instagram_url VARCHAR(500),
    website_url VARCHAR(500),
    support_email VARCHAR(160),
    support_phone VARCHAR(40),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS community_group (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    slug VARCHAR(200),
    description TEXT,
    cover_image_url VARCHAR(1000),
    icon_url VARCHAR(1000),
    group_type VARCHAR(30) NOT NULL,
    category VARCHAR(50),
    created_by BIGINT NOT NULL,
    member_count INTEGER NOT NULL,
    post_count INTEGER NOT NULL,
    is_active BOOLEAN NOT NULL,
    requires_approval BOOLEAN NOT NULL,
    allow_member_posts BOOLEAN NOT NULL,
    rules TEXT,
    tags VARCHAR(500),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS community_leader (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    designation VARCHAR(60) NOT NULL,
    committee VARCHAR(60),
    contact_phone VARCHAR(20),
    contact_email VARCHAR(120),
    display_order INTEGER NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS community_module (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    module_key VARCHAR(50) NOT NULL,
    module_label VARCHAR(100) NOT NULL,
    is_enabled BOOLEAN NOT NULL,
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS commute_booking (
    id BIGSERIAL PRIMARY KEY,
    ride_id BIGINT NOT NULL,
    passenger_id BIGINT NOT NULL,
    seats_booked INTEGER NOT NULL,
    pickup_note VARCHAR(255),
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS commute_favourite_route (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    label VARCHAR(60) NOT NULL,
    from_location VARCHAR(255) NOT NULL,
    to_location VARCHAR(255) NOT NULL,
    from_lat DOUBLE PRECISION,
    from_lng DOUBLE PRECISION,
    to_lat DOUBLE PRECISION,
    to_lng DOUBLE PRECISION,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS commute_rating (
    id BIGSERIAL PRIMARY KEY,
    ride_id BIGINT NOT NULL,
    rater_id BIGINT NOT NULL,
    rated_id BIGINT NOT NULL,
    score INTEGER NOT NULL,
    comment VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS commute_ride (
    id BIGSERIAL PRIMARY KEY,
    driver_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    from_location VARCHAR(255) NOT NULL,
    to_location VARCHAR(255) NOT NULL,
    from_lat DOUBLE PRECISION,
    from_lng DOUBLE PRECISION,
    to_lat DOUBLE PRECISION,
    to_lng DOUBLE PRECISION,
    departure_time TIMESTAMP NOT NULL,
    ride_type VARCHAR(20) NOT NULL,
    total_seats INTEGER NOT NULL,
    available_seats INTEGER NOT NULL,
    price_per_seat NUMERIC(14,2),
    is_free BOOLEAN NOT NULL,
    vehicle_type VARCHAR(50),
    vehicle_number VARCHAR(20),
    notes VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    is_recurring BOOLEAN NOT NULL,
    recurring_days VARCHAR(50),
    recurring_time TIME,
    ladies_only BOOLEAN NOT NULL,
    version BIGINT,
    distance_km DOUBLE PRECISION,
    actual_departure_time TIMESTAMP,
    actual_arrival_time TIMESTAMP,
    is_deleted BOOLEAN NOT NULL,
    deleted_at TIMESTAMP,
    vehicle_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS commute_vehicle (
    id BIGSERIAL PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    vehicle_type VARCHAR(50) NOT NULL,
    model VARCHAR(100),
    color VARCHAR(30),
    number_plate VARCHAR(20) NOT NULL,
    is_default BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS contact (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    title VARCHAR(100),
    contact_number VARCHAR(20) NOT NULL,
    email VARCHAR(100) NOT NULL
);

CREATE TABLE IF NOT EXISTS chat_participant (
    id BIGSERIAL PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    last_read_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS dining_event (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(1000),
    date DATE NOT NULL,
    time TIME NOT NULL,
    venue VARCHAR(300),
    max_capacity INTEGER,
    current_rsvps INTEGER,
    price_per_person NUMERIC(10,2),
    menu_description VARCHAR(2000),
    host_user_id BIGINT,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS dining_rsvp (
    id BIGSERIAL PRIMARY KEY,
    dining_event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    guest_count INTEGER NOT NULL,
    special_requests VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS email_dynamic_field (
    id BIGSERIAL PRIMARY KEY,
    category VARCHAR(80) NOT NULL,
    field_key VARCHAR(120) NOT NULL,
    display_name VARCHAR(140) NOT NULL,
    sample_value VARCHAR(500),
    description VARCHAR(500),
    is_active BOOLEAN NOT NULL,
    sort_order INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS email_footer (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    html_content TEXT NOT NULL,
    layout_json TEXT,
    is_active BOOLEAN NOT NULL,
    version INTEGER NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS email_header (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    html_content TEXT NOT NULL,
    layout_json TEXT,
    is_active BOOLEAN NOT NULL,
    version INTEGER NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS email_otp (
    id BIGSERIAL PRIMARY KEY,
    email VARCHAR(255) NOT NULL,
    code_hash VARCHAR(100) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    attempts INTEGER NOT NULL,
    consumed BOOLEAN NOT NULL,
    verified BOOLEAN NOT NULL,
    verified_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS email_template (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    template_code VARCHAR(80) NOT NULL,
    template_name VARCHAR(160) NOT NULL,
    category VARCHAR(80),
    subject VARCHAR(240) NOT NULL,
    html_content TEXT NOT NULL,
    layout_json TEXT,
    header_id BIGINT,
    footer_id BIGINT,
    status VARCHAR(20) NOT NULL,
    version INTEGER NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS email_template_version (
    id BIGSERIAL PRIMARY KEY,
    template_id BIGINT NOT NULL,
    version INTEGER NOT NULL,
    subject VARCHAR(240) NOT NULL,
    html_content TEXT NOT NULL,
    layout_json TEXT,
    header_id BIGINT,
    footer_id BIGINT,
    status VARCHAR(20) NOT NULL,
    created_by BIGINT,
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS event_department (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    event_id BIGINT,
    name VARCHAR(120) NOT NULL,
    head_name VARCHAR(120),
    total_target INTEGER NOT NULL,
    present_count INTEGER NOT NULL,
    color VARCHAR(30),
    description TEXT,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS event_prospectus_config (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT,
    event_title VARCHAR(200),
    bank_name VARCHAR(150),
    account_name VARCHAR(150),
    account_number VARCHAR(100),
    ifsc_code VARCHAR(50),
    upi_id VARCHAR(100),
    qr_code_url VARCHAR(500),
    helplines_json TEXT,
    contacts_json TEXT,
    packages_json TEXT,
    donations_json TEXT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS expense (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    amount NUMERIC(12,2) NOT NULL,
    category VARCHAR(30) NOT NULL,
    description VARCHAR(1000),
    receipt_file_name VARCHAR(255),
    receipt_url VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    community_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS generator_amc_contracts (
    id BIGSERIAL PRIMARY KEY,
    generator_id BIGINT NOT NULL,
    vendor_name VARCHAR(150) NOT NULL,
    contract_number VARCHAR(80) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    annual_cost NUMERIC(12,2) NOT NULL,
    visits_included INTEGER NOT NULL,
    visits_completed INTEGER NOT NULL,
    emergency_helpline VARCHAR(100),
    sla_hours INTEGER,
    status VARCHAR(30) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS generator_assets (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    make_model VARCHAR(120) NOT NULL,
    serial_number VARCHAR(80) NOT NULL,
    capacity_kva INTEGER NOT NULL,
    location VARCHAR(150),
    fuel_tank_capacity_liters NUMERIC(10,2) NOT NULL,
    current_fuel_liters NUMERIC(10,2) NOT NULL,
    total_run_hours NUMERIC(10,2) NOT NULL,
    last_service_hours NUMERIC(10,2) NOT NULL,
    service_interval_hours INTEGER NOT NULL,
    battery_voltage NUMERIC(5,2),
    coolant_temp_celsius INTEGER,
    oil_pressure_bar NUMERIC(4,2),
    status VARCHAR(30) NOT NULL,
    amc_vendor VARCHAR(150),
    amc_expiry_date DATE,
    meter_serial_number VARCHAR(100),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS generator_fuel_refills (
    id BIGSERIAL PRIMARY KEY,
    generator_id BIGINT NOT NULL,
    refill_date DATE NOT NULL,
    quantity_liters NUMERIC(10,2) NOT NULL,
    price_per_liter NUMERIC(8,2) NOT NULL,
    total_cost NUMERIC(12,2) NOT NULL,
    supplier_name VARCHAR(150),
    bill_number VARCHAR(80),
    entered_by VARCHAR(120),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS generator_run_logs (
    id BIGSERIAL PRIMARY KEY,
    generator_id BIGINT NOT NULL,
    start_time TIMESTAMP NOT NULL,
    end_time TIMESTAMP NOT NULL,
    duration_hours NUMERIC(8,2) NOT NULL,
    start_fuel_liters NUMERIC(10,2) NOT NULL,
    end_fuel_liters NUMERIC(10,2) NOT NULL,
    diesel_consumed_liters NUMERIC(10,2) NOT NULL,
    units_generated_kwh NUMERIC(12,2) NOT NULL,
    fuel_efficiency_kwh_per_l NUMERIC(6,2),
    reason VARCHAR(40) NOT NULL,
    operator_name VARCHAR(120),
    notes TEXT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS generator_service_records (
    id BIGSERIAL PRIMARY KEY,
    generator_id BIGINT NOT NULL,
    service_type VARCHAR(40) NOT NULL,
    service_date DATE NOT NULL,
    run_hours_at_service NUMERIC(10,2) NOT NULL,
    vendor_name VARCHAR(150),
    technician_name VARCHAR(120),
    cost NUMERIC(12,2),
    parts_replaced TEXT,
    notes TEXT,
    status VARCHAR(30) NOT NULL,
    ticket_id VARCHAR(50),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS grocery_item (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    category VARCHAR(100),
    unit VARCHAR(50),
    price_per_unit NUMERIC(10,2) NOT NULL,
    available BOOLEAN NOT NULL,
    image_url VARCHAR(500),
    vendor_name VARCHAR(200),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS grocery_order (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    total_amount NUMERIC(12,2) NOT NULL,
    status VARCHAR(20) NOT NULL,
    delivery_address VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS grocery_order_item (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    grocery_item_id BIGINT NOT NULL,
    quantity INTEGER NOT NULL,
    subtotal NUMERIC(10,2) NOT NULL
);

CREATE TABLE IF NOT EXISTS group_membership (
    id BIGSERIAL PRIMARY KEY,
    group_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    notifications_enabled BOOLEAN NOT NULL,
    joined_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS inventory_category (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    parent_id BIGINT,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inventory_items (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    category VARCHAR(40) NOT NULL,
    location VARCHAR(80),
    serial_number VARCHAR(80),
    vendor_name VARCHAR(120),
    purchase_date DATE,
    warranty_expiry_date DATE,
    status VARCHAR(30) NOT NULL,
    original_cost NUMERIC(12,2) NOT NULL,
    tco NUMERIC(12,2) NOT NULL,
    qr_code_id VARCHAR(40),
    depreciation_method VARCHAR(30),
    useful_life_months INTEGER,
    salvage_value NUMERIC(12,2),
    current_value NUMERIC(12,2),
    next_maintenance_due_at DATE,
    last_audited_at TIMESTAMP,
    audit_variance INTEGER,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS inventory_location (
    id BIGSERIAL PRIMARY KEY,
    complete_name VARCHAR(200) NOT NULL,
    usage VARCHAR(20) NOT NULL,
    barcode VARCHAR(100),
    warehouse_id BIGINT,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inventory_lot (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    product_id BIGINT NOT NULL,
    expiration_date DATE,
    notes TEXT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS inventory_move_line (
    id BIGSERIAL PRIMARY KEY,
    picking_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    product_qty NUMERIC(12,2) NOT NULL,
    qty_done NUMERIC(12,2) NOT NULL,
    location_id BIGINT NOT NULL,
    location_dest_id BIGINT NOT NULL,
    lot_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS inventory_picking (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(50) NOT NULL,
    state VARCHAR(20) NOT NULL,
    picking_type_id BIGINT NOT NULL,
    location_id BIGINT NOT NULL,
    location_dest_id BIGINT NOT NULL,
    partner_id BIGINT,
    scheduled_date TIMESTAMP,
    date_done TIMESTAMP,
    origin VARCHAR(200),
    backorder_id BIGINT,
    community_id BIGINT,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inventory_picking_type (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    code VARCHAR(20) NOT NULL,
    sequence_prefix VARCHAR(20) NOT NULL,
    warehouse_id BIGINT NOT NULL,
    default_location_src_id BIGINT,
    default_location_dest_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS inventory_product (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    default_code VARCHAR(50),
    barcode VARCHAR(100),
    list_price NUMERIC(12,2) NOT NULL,
    standard_price NUMERIC(12,2) NOT NULL,
    type VARCHAR(20) NOT NULL,
    tracking VARCHAR(10) NOT NULL,
    valuation_method VARCHAR(20),
    category_id BIGINT,
    community_id BIGINT,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inventory_scrap (
    id BIGSERIAL PRIMARY KEY,
    product_id BIGINT NOT NULL,
    lot_id BIGINT,
    location_id BIGINT NOT NULL,
    scrap_location_id BIGINT NOT NULL,
    quantity NUMERIC(12,2) NOT NULL,
    reason VARCHAR(500),
    state VARCHAR(20) NOT NULL,
    scrapped_by BIGINT,
    scrapped_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS inventory_sequence (
    id BIGSERIAL PRIMARY KEY,
    prefix VARCHAR(20) NOT NULL,
    next_val BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS inventory_transactions (
    id BIGSERIAL PRIMARY KEY,
    item_id BIGINT NOT NULL,
    borrowed_by VARCHAR(120) NOT NULL,
    borrowed_by_flat VARCHAR(30) NOT NULL,
    borrowed_at TIMESTAMP NOT NULL,
    expected_return_at VARCHAR(60) NOT NULL,
    returned_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS inventory_warehouse (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    code VARCHAR(10) NOT NULL,
    reception_steps VARCHAR(20) NOT NULL,
    delivery_steps VARCHAR(20) NOT NULL,
    community_id BIGINT,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS invoice (
    id BIGSERIAL PRIMARY KEY,
    invoice_number VARCHAR(30) NOT NULL,
    resident_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    expense_id BIGINT,
    taxable_amount NUMERIC(12,2) NOT NULL,
    cgst NUMERIC(12,2) NOT NULL,
    sgst NUMERIC(12,2) NOT NULL,
    total_amount NUMERIC(12,2) NOT NULL,
    due_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    pdf_url VARCHAR(500),
    paid_at TIMESTAMP,
    generated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS invoice_category (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    name VARCHAR(120) NOT NULL,
    code VARCHAR(60),
    description TEXT,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS invoice_line_items (
    id BIGSERIAL PRIMARY KEY,
    invoice_id BIGINT NOT NULL,
    item_id BIGINT,
    description VARCHAR(255) NOT NULL,
    quantity NUMERIC(12,2),
    unit_price NUMERIC(12,2) NOT NULL,
    total_price NUMERIC(12,2) NOT NULL,
    cgst NUMERIC(12,2),
    sgst NUMERIC(12,2),
    igst NUMERIC(12,2),
    expense_category VARCHAR(40) NOT NULL
);

CREATE TABLE IF NOT EXISTS ledger_account (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    account_code VARCHAR(20) NOT NULL,
    account_name VARCHAR(100) NOT NULL,
    account_type VARCHAR(20) NOT NULL,
    parent_account_id BIGINT,
    current_balance NUMERIC(14,2) NOT NULL,
    is_system_account BOOLEAN NOT NULL,
    active BOOLEAN NOT NULL,
    description VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS ledger_entry (
    id BIGSERIAL PRIMARY KEY,
    journal_id VARCHAR(40) NOT NULL,
    community_id BIGINT NOT NULL,
    account_id BIGINT NOT NULL,
    entry_type VARCHAR(10) NOT NULL,
    amount NUMERIC(14,2) NOT NULL,
    reference_type VARCHAR(30),
    reference_id BIGINT,
    narration VARCHAR(255),
    posted_at TIMESTAMP NOT NULL,
    posted_by BIGINT,
    fiscal_year INTEGER NOT NULL,
    fiscal_period INTEGER NOT NULL,
    is_reversed BOOLEAN NOT NULL,
    reversal_journal_id VARCHAR(40)
);

CREATE TABLE IF NOT EXISTS maintenance_records (
    id BIGSERIAL PRIMARY KEY,
    asset_id BIGINT NOT NULL,
    maintenance_date DATE NOT NULL,
    type VARCHAR(40) NOT NULL,
    description VARCHAR(255),
    cost NUMERIC(12,2),
    performed_by VARCHAR(120),
    status VARCHAR(30) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS meal_plan (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(1000),
    price_per_meal NUMERIC(10,2) NOT NULL,
    meals_per_day INTEGER NOT NULL,
    meal_type VARCHAR(20) NOT NULL,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS meal_subscription (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    meal_plan_id BIGINT NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    delivery_address VARCHAR(500),
    special_instructions VARCHAR(1000),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS meter_readings (
    id BIGSERIAL PRIMARY KEY,
    meter_id BIGINT NOT NULL,
    reading_value NUMERIC(14,2) NOT NULL,
    reading_date DATE NOT NULL,
    consumption NUMERIC(14,2),
    unit VARCHAR(20),
    billed_amount NUMERIC(14,2),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS notification (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    community_id BIGINT,
    type VARCHAR(50) NOT NULL,
    category VARCHAR(50),
    title VARCHAR(255) NOT NULL,
    body TEXT,
    icon VARCHAR(50),
    action_url VARCHAR(500),
    reference_type VARCHAR(50),
    reference_id BIGINT,
    priority VARCHAR(20),
    channels VARCHAR(200),
    is_read BOOLEAN,
    read_at TIMESTAMP,
    is_dismissed BOOLEAN,
    metadata TEXT,
    expires_at TIMESTAMP,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS organizations (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    code VARCHAR(50) NOT NULL,
    business_registration_no VARCHAR(100),
    contact_email VARCHAR(120),
    contact_phone VARCHAR(20),
    tier VARCHAR(30),
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS pantry_item (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    category VARCHAR(100),
    quantity DOUBLE PRECISION NOT NULL,
    unit VARCHAR(50),
    expiry_date DATE,
    low_stock_threshold DOUBLE PRECISION,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS personal_budgets (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    category VARCHAR(50) NOT NULL,
    monthly_limit NUMERIC(14,2) NOT NULL,
    spent NUMERIC(14,2) NOT NULL,
    month INTEGER NOT NULL,
    year INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS personal_goals (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    target_amount NUMERIC(14,2) NOT NULL,
    saved_amount NUMERIC(14,2) NOT NULL,
    deadline DATE,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS personal_transactions (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    type VARCHAR(20) NOT NULL,
    category VARCHAR(50) NOT NULL,
    amount NUMERIC(14,2) NOT NULL,
    description VARCHAR(255),
    date DATE NOT NULL,
    payment_method VARCHAR(50),
    recurring BOOLEAN NOT NULL,
    recurring_interval VARCHAR(30),
    attachment_url VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS poll_vote (
    id BIGSERIAL PRIMARY KEY,
    post_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    selected_option VARCHAR(255) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS purchase_requests (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(160) NOT NULL,
    description VARCHAR(1000) NOT NULL,
    category VARCHAR(40) NOT NULL,
    estimated_amount NUMERIC(12,2) NOT NULL,
    status VARCHAR(40) NOT NULL,
    vendor_id BIGINT,
    requested_by VARCHAR(120) NOT NULL,
    needed_by DATE,
    approval_notes VARCHAR(500),
    purchase_order_number VARCHAR(80),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS roles (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    community_id BIGINT,
    community VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS role_permissions (
    id BIGSERIAL PRIMARY KEY,
    role VARCHAR(50),
    role_id BIGINT,
    permission_key VARCHAR(100) NOT NULL,
    user_id BIGINT
);

CREATE TABLE IF NOT EXISTS community_smart_meters (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    flat_number VARCHAR(20) NOT NULL,
    meter_type VARCHAR(20) NOT NULL,
    meter_serial VARCHAR(50) NOT NULL,
    location VARCHAR(100),
    active BOOLEAN NOT NULL,
    last_reading NUMERIC(14,2),
    last_reading_date DATE,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS society_dues (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    flat_number VARCHAR(20) NOT NULL,
    resident_user_id BIGINT,
    amount NUMERIC(14,2) NOT NULL,
    due_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    category VARCHAR(30) NOT NULL,
    period VARCHAR(30),
    paid_date DATE,
    receipt_url VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS society_expense_records (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    amount NUMERIC(14,2) NOT NULL,
    category VARCHAR(50) NOT NULL,
    vendor VARCHAR(100),
    approved_by VARCHAR(100),
    date DATE NOT NULL,
    receipt_url VARCHAR(500),
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS tank_cleaning_schedules (
    id BIGSERIAL PRIMARY KEY,
    tank_id BIGINT NOT NULL,
    last_cleaned_date DATE NOT NULL,
    next_due_date DATE NOT NULL,
    cleaning_type VARCHAR(60) NOT NULL,
    vendor_name VARCHAR(150),
    cost NUMERIC(10,2),
    status VARCHAR(30) NOT NULL,
    certificate_url VARCHAR(255),
    notes TEXT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS tenant_resource_quota (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    resource_type VARCHAR(40) NOT NULL,
    max_concurrent_queries INTEGER,
    max_rows_per_export INTEGER,
    rate_limit_per_minute INTEGER,
    priority_weight INTEGER,
    burst_tokens INTEGER,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS trending_topic (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    topic VARCHAR(200) NOT NULL,
    topic_type VARCHAR(30) NOT NULL,
    post_count INTEGER NOT NULL,
    engagement_count INTEGER NOT NULL,
    score DOUBLE PRECISION NOT NULL,
    time_window_hours INTEGER NOT NULL,
    calculated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS turnstiles (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    location VARCHAR(200),
    type VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    last_heartbeat TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS user_badge (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    badge_type VARCHAR(50) NOT NULL,
    title VARCHAR(100) NOT NULL,
    description VARCHAR(500),
    icon VARCHAR(10),
    points_value INTEGER NOT NULL,
    earned_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS user_engagement_score (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    total_points INTEGER NOT NULL,
    posts_count INTEGER NOT NULL,
    comments_count INTEGER NOT NULL,
    reactions_given INTEGER NOT NULL,
    reactions_received INTEGER NOT NULL,
    groups_joined INTEGER NOT NULL,
    events_attended INTEGER NOT NULL,
    helpful_count INTEGER NOT NULL,
    volunteer_points INTEGER NOT NULL,
    current_streak INTEGER NOT NULL,
    longest_streak INTEGER NOT NULL,
    level INTEGER NOT NULL,
    rank_position INTEGER,
    last_activity_at TIMESTAMP,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS user_hub_usage (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    hub_id VARCHAR(50) NOT NULL,
    hub_label VARCHAR(100),
    click_count INTEGER NOT NULL,
    last_used_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS user_society_role (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    role_type VARCHAR(40) NOT NULL,
    flat_no VARCHAR(20),
    is_primary BOOLEAN NOT NULL,
    active BOOLEAN NOT NULL,
    notes VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vendors (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    gst_number VARCHAR(30),
    pan VARCHAR(20),
    contact_person VARCHAR(120),
    mobile VARCHAR(20),
    email VARCHAR(120),
    bank_details VARCHAR(255),
    categories VARCHAR(120),
    rating INTEGER,
    active BOOLEAN NOT NULL,
    contract_start_date VARCHAR(255),
    contract_end_date VARCHAR(255),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS invoices (
    id BIGSERIAL PRIMARY KEY,
    invoice_number VARCHAR(60) NOT NULL,
    invoice_date VARCHAR(40) NOT NULL,
    vendor_name VARCHAR(120) NOT NULL,
    vendor_id BIGINT,
    vendor_gst_number VARCHAR(30),
    total_amount NUMERIC(12,2) NOT NULL,
    taxable_amount NUMERIC(12,2),
    cgst NUMERIC(12,2),
    sgst NUMERIC(12,2),
    igst NUMERIC(12,2),
    expense_category VARCHAR(40),
    status VARCHAR(30) NOT NULL,
    payment_status VARCHAR(30) NOT NULL,
    payment_mode VARCHAR(30),
    payment_reference VARCHAR(120),
    due_date DATE,
    paid_at TIMESTAMP,
    purchase_request_id BIGINT,
    purchase_order_number VARCHAR(80),
    uploaded_by VARCHAR(120) NOT NULL,
    receipt_url VARCHAR(255) NOT NULL,
    approval_notes VARCHAR(255),
    approved_at TIMESTAMP,
    rejected_at TIMESTAMP,
    upi_id VARCHAR(64),
    bank_details VARCHAR(255),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS water_pumps (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    pump_type VARCHAR(50) NOT NULL,
    location VARCHAR(150),
    rated_kw NUMERIC(6,2) NOT NULL,
    duty_cycle_hours INTEGER NOT NULL,
    total_run_hours NUMERIC(10,2) NOT NULL,
    status VARCHAR(30) NOT NULL,
    is_duty_pump BOOLEAN NOT NULL,
    motor_health_rating VARCHAR(30),
    last_service_date DATE,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS water_pump_run_logs (
    id BIGSERIAL PRIMARY KEY,
    pump_id BIGINT NOT NULL,
    start_time TIMESTAMP NOT NULL,
    end_time TIMESTAMP NOT NULL,
    duration_hours NUMERIC(8,2) NOT NULL,
    flow_rate_lpm NUMERIC(8,2),
    energy_kwh NUMERIC(8,2),
    operator_name VARCHAR(120),
    notes TEXT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS water_quality_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    test_date TIMESTAMP NOT NULL,
    source_location VARCHAR(80) NOT NULL,
    ph NUMERIC(4,2) NOT NULL,
    tds_ppm INTEGER NOT NULL,
    hardness_ppm INTEGER NOT NULL,
    residual_chlorine_ppm NUMERIC(4,2),
    turbidity_ntu NUMERIC(4,2),
    status VARCHAR(30) NOT NULL,
    tested_by VARCHAR(120),
    lab_report_url VARCHAR(255),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS water_storage_tanks (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(120) NOT NULL,
    tank_type VARCHAR(50) NOT NULL,
    location VARCHAR(150),
    capacity_liters NUMERIC(12,2) NOT NULL,
    current_level_liters NUMERIC(12,2) NOT NULL,
    low_level_threshold_liters NUMERIC(12,2) NOT NULL,
    sensor_status VARCHAR(30) NOT NULL,
    last_telemetry_time TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS water_tanker_deliveries (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    delivery_date TIMESTAMP NOT NULL,
    vendor_name VARCHAR(150) NOT NULL,
    vehicle_number VARCHAR(50) NOT NULL,
    capacity_liters NUMERIC(10,2) NOT NULL,
    cost NUMERIC(10,2) NOT NULL,
    invoice_number VARCHAR(100),
    driver_phone VARCHAR(50),
    target_tank_id BIGINT,
    approved_by VARCHAR(120),
    status VARCHAR(30) NOT NULL,
    notes TEXT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS water_treatment_logs (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    plant_type VARCHAR(30) NOT NULL,
    operation_type VARCHAR(50) NOT NULL,
    log_date TIMESTAMP NOT NULL,
    quantity_used_kg NUMERIC(8,2),
    operator_name VARCHAR(120),
    notes TEXT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS audience_segment_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    segment_name VARCHAR(255),
    segment_criteria VARCHAR(255),
    expected_recipients INTEGER,
    actual_recipients INTEGER,
    tower_filter BOOLEAN,
    wing_filter BOOLEAN,
    floor_range_filter BOOLEAN,
    owner_tenant_filter BOOLEAN,
    language_filter BOOLEAN,
    notice_language VARCHAR(255),
    translation_accurate BOOLEAN,
    exclude_list_applied BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS digital_signage_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    screen_location VARCHAR(255),
    content_type VARCHAR(255),
    scheduled_slots INTEGER,
    displayed_slots INTEGER,
    auto_rotation BOOLEAN,
    rotation_interval_sec INTEGER,
    emergency_override BOOLEAN,
    content_expired BOOLEAN,
    offline_mode BOOLEAN,
    resolution VARCHAR(255),
    brightness_auto_adjust BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS notice (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    body VARCHAR(5000) NOT NULL,
    category VARCHAR(20) NOT NULL,
    priority VARCHAR(10) NOT NULL,
    target_audience VARCHAR(20) NOT NULL,
    target_block VARCHAR(50),
    pinned BOOLEAN NOT NULL,
    requires_acknowledgement BOOLEAN NOT NULL,
    attachments VARCHAR(2000),
    status VARCHAR(20) NOT NULL,
    scheduled_publish_at TIMESTAMP,
    expires_on DATE,
    author_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS notice_delivery_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    notice_type VARCHAR(255),
    notice_title VARCHAR(255),
    target_residents INTEGER,
    delivered_count INTEGER,
    read_count INTEGER,
    acknowledged_count INTEGER,
    delivery_rate DOUBLE PRECISION,
    read_rate DOUBLE PRECISION,
    channel_used VARCHAR(255),
    push_sent BOOLEAN,
    sms_sent BOOLEAN,
    email_sent BOOLEAN,
    whatsapp_sent BOOLEAN,
    retry_attempts INTEGER,
    legal_read_receipt BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS notice_read_receipt (
    id BIGSERIAL PRIMARY KEY,
    notice_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    read_at TIMESTAMP NOT NULL,
    acknowledged_at TIMESTAMP,
    is_acknowledged BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS notice_audience_groups (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    name VARCHAR(255),
    description VARCHAR(255),
    dynamic BOOLEAN,
    system_defined BOOLEAN,
    rule_expression TEXT,
    cached_member_count INTEGER,
    last_evaluated_at TIMESTAMP,
    group_status VARCHAR(50),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS notice_audience_members (
    id BIGSERIAL PRIMARY KEY,
    audience_group_id BIGINT,
    community_id VARCHAR(255),
    flat_number VARCHAR(255),
    tower_name VARCHAR(255),
    resident_name VARCHAR(255),
    email VARCHAR(255),
    phone VARCHAR(255),
    user_id BIGINT,
    ownership_type VARCHAR(50),
    matched_by_rule BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS notice_audience_rules (
    id BIGSERIAL PRIMARY KEY,
    audience_group_id BIGINT,
    field VARCHAR(50),
    operator VARCHAR(50),
    value VARCHAR(255),
    conjunction VARCHAR(50),
    rule_order INTEGER,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS notice_delivery_channels (
    id BIGSERIAL PRIMARY KEY,
    notice_id BIGINT,
    community_id VARCHAR(255),
    channel_type VARCHAR(50),
    channel_status VARCHAR(50),
    total_sent INTEGER,
    total_delivered INTEGER,
    total_opened INTEGER,
    total_failed INTEGER,
    total_bounced INTEGER,
    dispatch_started_at TIMESTAMP,
    dispatch_completed_at TIMESTAMP,
    delivery_rate_percent DOUBLE PRECISION,
    open_rate_percent DOUBLE PRECISION,
    provider_ref VARCHAR(255),
    error_summary VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS notice_read_receipts (
    id BIGSERIAL PRIMARY KEY,
    notice_id BIGINT,
    community_id VARCHAR(255),
    flat_number VARCHAR(255),
    tower_name VARCHAR(255),
    recipient_name VARCHAR(255),
    recipient_email VARCHAR(255),
    recipient_phone VARCHAR(255),
    recipient_user_id BIGINT,
    beacon_status VARCHAR(50),
    sent_at TIMESTAMP,
    delivered_at TIMESTAMP,
    opened_at TIMESTAMP,
    acknowledged_at TIMESTAMP,
    delivered_via VARCHAR(50),
    device_info VARCHAR(255),
    ip_address VARCHAR(255),
    beacon_tracking_id VARCHAR(255),
    legally_valid BOOLEAN,
    signature_hash VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS statutory_notices (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    title VARCHAR(255),
    body TEXT,
    body_html TEXT,
    category VARCHAR(50),
    priority VARCHAR(50),
    status VARCHAR(50),
    statutory BOOLEAN,
    read_receipt_required BOOLEAN,
    published_by VARCHAR(255),
    published_by_role VARCHAR(255),
    published_at TIMESTAMP,
    effective_date DATE,
    expiry_date DATE,
    attachment_url VARCHAR(255),
    attachment_name VARCHAR(255),
    audience_group_id BIGINT,
    total_recipients INTEGER,
    delivered_count INTEGER,
    opened_count INTEGER,
    pinned BOOLEAN,
    display_order INTEGER,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS notification_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    notification_id VARCHAR(100) NOT NULL,
    user_id BIGINT NOT NULL,
    category VARCHAR(50) NOT NULL,
    channel VARCHAR(30) NOT NULL,
    priority VARCHAR(30) NOT NULL,
    title VARCHAR(255) NOT NULL,
    body TEXT,
    status VARCHAR(50) NOT NULL,
    error_reason TEXT,
    provider_message_id VARCHAR(100),
    metadata_json TEXT,
    delivered_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS notification_preferences (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    category VARCHAR(50) NOT NULL,
    channel VARCHAR(30) NOT NULL,
    is_enabled BOOLEAN NOT NULL,
    quiet_hours_enabled BOOLEAN NOT NULL,
    quiet_hours_start VARCHAR(10),
    quiet_hours_end VARCHAR(10),
    timezone VARCHAR(50),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS whatsapp_delivery_logs (
    id BIGSERIAL PRIMARY KEY,
    recipient_phone VARCHAR(20) NOT NULL,
    template_name VARCHAR(100) NOT NULL,
    parameters_json TEXT,
    status VARCHAR(50) NOT NULL,
    provider_message_id VARCHAR(100),
    error_message TEXT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS alert_escalation_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    alert_name VARCHAR(255),
    severity VARCHAR(255),
    channel VARCHAR(255),
    trigger_threshold INTEGER,
    actual_value INTEGER,
    alert_fired BOOLEAN,
    alert_delay_seconds INTEGER,
    escalated BOOLEAN,
    escalated_to VARCHAR(255),
    escalation_delay_minutes INTEGER,
    acknowledged BOOLEAN,
    resolved BOOLEAN,
    mttr_minutes INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS api_latency_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    endpoint VARCHAR(255),
    http_method VARCHAR(255),
    p50_ms INTEGER,
    p95_ms INTEGER,
    p99_ms INTEGER,
    sla_ms INTEGER,
    sla_met BOOLEAN,
    request_count INTEGER,
    error_count INTEGER,
    error_rate DOUBLE PRECISION,
    tracing_enabled BOOLEAN,
    trace_id VARCHAR(255),
    slow_query_detected BOOLEAN,
    slow_query_ms INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS release_telemetry_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    release_version VARCHAR(255),
    previous_version VARCHAR(255),
    rollout_percent INTEGER,
    crash_count INTEGER,
    crash_rate DOUBLE PRECISION,
    previous_crash_rate DOUBLE PRECISION,
    crash_rate_regression BOOLEAN,
    anr_count INTEGER,
    anr_rate DOUBLE PRECISION,
    feature_flag_enabled BOOLEAN,
    feature_flag_name VARCHAR(255),
    adoption_percent INTEGER,
    auto_rollback_triggered BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS anpr_gate_event (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    gate_id VARCHAR(50) NOT NULL,
    direction VARCHAR(10) NOT NULL,
    plate_number VARCHAR(20),
    raw_ocr_text VARCHAR(50),
    confidence DOUBLE PRECISION,
    plate_format VARCHAR(20),
    barrier_action VARCHAR(10) NOT NULL,
    anpr_status VARCHAR(30),
    matched_vehicle_id BIGINT,
    matched_visitor_pass_id BIGINT,
    matched_resident_name VARCHAR(100),
    processing_ms DOUBLE PRECISION,
    external_event_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS ev_chargers (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    charger_code VARCHAR(255) NOT NULL,
    power_kw NUMERIC(19,4) NOT NULL,
    status VARCHAR(255) NOT NULL,
    current_session_id BIGINT,
    bay_id BIGINT,
    connector_type VARCHAR(255),
    max_session_minutes INTEGER,
    overstay_penalty_per_hour NUMERIC(19,4),
    rate_per_kwh NUMERIC(19,4),
    version BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS ev_charging_sessions (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    charger_id BIGINT NOT NULL,
    flat_number VARCHAR(255) NOT NULL,
    user_id BIGINT NOT NULL,
    vehicle_number VARCHAR(255) NOT NULL,
    status VARCHAR(255) NOT NULL,
    queue_position INTEGER,
    start_time TIMESTAMP WITH TIME ZONE,
    end_time TIMESTAMP WITH TIME ZONE,
    energy_kwh NUMERIC(19,4),
    energy_cost NUMERIC(19,4),
    overstay_minutes INTEGER,
    overstay_penalty NUMERIC(19,4),
    total_amount NUMERIC(19,4),
    billed_to_maintenance BOOLEAN,
    ocpp_transaction_id VARCHAR(255),
    max_session_minutes INTEGER,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS parking_bays (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    basement VARCHAR(255) NOT NULL,
    bay_number VARCHAR(255) NOT NULL,
    bay_type VARCHAR(255) NOT NULL,
    vehicle_clearance VARCHAR(255) NOT NULL,
    max_height_cm INTEGER,
    floor_distance_rank INTEGER,
    status VARCHAR(255) NOT NULL,
    assigned_flat VARCHAR(255),
    current_vehicle_number VARCHAR(255),
    current_booking_id BIGINT,
    has_ev_charger BOOLEAN,
    ev_charger_id BIGINT,
    version BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS parking_bookings (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    bay_id BIGINT NOT NULL,
    vehicle_number VARCHAR(255) NOT NULL,
    vehicle_type VARCHAR(255) NOT NULL,
    visitor_name VARCHAR(255),
    host_flat VARCHAR(255) NOT NULL,
    booking_type VARCHAR(255) NOT NULL,
    status VARCHAR(255) NOT NULL,
    check_in_time TIMESTAMP WITH TIME ZONE NOT NULL,
    check_out_time TIMESTAMP WITH TIME ZONE,
    assigned_basement VARCHAR(255),
    assigned_bay_number VARCHAR(255),
    actual_bay_id BIGINT,
    wrong_park_detected BOOLEAN,
    violation_type VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS parking_slot (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    slot_number VARCHAR(20) NOT NULL,
    zone VARCHAR(40),
    floor VARCHAR(20),
    slot_type VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    assigned_to_id BIGINT,
    vehicle_id BIGINT,
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.parking_spot (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    spot_number VARCHAR(50) NOT NULL,
    level VARCHAR(50) NOT NULL,
    spot_type VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    vehicle_number VARCHAR(50),
    owner_name VARCHAR(100),
    owner_flat VARCHAR(50),
    assigned_user_id BIGINT,
    notes VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.parking_visitor_pass (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    pass_code VARCHAR(50) NOT NULL,
    visitor_name VARCHAR(100) NOT NULL,
    visitor_phone VARCHAR(20),
    vehicle_number VARCHAR(50) NOT NULL,
    vehicle_type VARCHAR(20) NOT NULL,
    spot_id BIGINT,
    valid_from TIMESTAMP NOT NULL,
    valid_until TIMESTAMP NOT NULL,
    purpose VARCHAR(255),
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS resident_vehicle (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    owner_id BIGINT NOT NULL,
    vehicle_type VARCHAR(30) NOT NULL,
    make VARCHAR(60),
    model VARCHAR(60),
    color VARCHAR(30),
    number_plate VARCHAR(20) NOT NULL,
    parking_slot_id BIGINT,
    sticker_number VARCHAR(30),
    gate_whitelisted BOOLEAN NOT NULL,
    is_primary BOOLEAN NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vehicle_stickers (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    vehicle_number VARCHAR(255) NOT NULL,
    sticker_code VARCHAR(255) NOT NULL,
    flat_number VARCHAR(255) NOT NULL,
    owner_user_id BIGINT NOT NULL,
    vehicle_type VARCHAR(255) NOT NULL,
    assigned_bay_id BIGINT,
    active BOOLEAN NOT NULL,
    owner_phone_hash VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS ev_charger (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    parking_slot VARCHAR(255),
    device_id VARCHAR(60) NOT NULL,
    connector_type VARCHAR(30) NOT NULL,
    max_kw_rating DOUBLE PRECISION NOT NULL,
    status VARCHAR(20) NOT NULL,
    current_power_kw NUMERIC(8,2),
    latest_meter_kwh DOUBLE PRECISION,
    last_fault_code VARCHAR(64),
    last_heartbeat_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS ev_charging_rate (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    rate_name VARCHAR(60) NOT NULL,
    unit_rate_per_kwh NUMERIC(10,2) NOT NULL,
    peak_rate_per_kwh NUMERIC(10,2) NOT NULL,
    peak_start_hour INTEGER NOT NULL,
    peak_end_hour INTEGER NOT NULL,
    minimum_bill_amount NUMERIC(10,2) NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS ev_charging_session (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    charger_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    vehicle_id BIGINT,
    started_at TIMESTAMP NOT NULL,
    ended_at TIMESTAMP,
    start_meter_kwh DOUBLE PRECISION NOT NULL,
    end_meter_kwh DOUBLE PRECISION,
    total_kwh DOUBLE PRECISION,
    total_cost NUMERIC(10,2),
    status VARCHAR(20) NOT NULL,
    cfbos_wallet_transaction_id BIGINT,
    stop_reason VARCHAR(100)
);

CREATE TABLE IF NOT EXISTS ev_telemetry_heartbeats (
    id BIGSERIAL PRIMARY KEY,
    charger_id BIGINT NOT NULL,
    session_id BIGINT,
    timestamp TIMESTAMP NOT NULL,
    power_kw NUMERIC(8,2),
    voltage NUMERIC(6,2),
    current_amps NUMERIC(6,2),
    temperature_celsius NUMERIC(5,1),
    meter_reading_kwh DOUBLE PRECISION,
    state_of_charge_percent NUMERIC(5,2),
    error_code VARCHAR(64)
);

CREATE TABLE IF NOT EXISTS manacommunity.patrol_breach_incident (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    checkpoint_id BIGINT NOT NULL,
    guard_user_id BIGINT,
    shift_id BIGINT,
    expected_deadline TIMESTAMP NOT NULL,
    breach_type VARCHAR(30) NOT NULL,
    escalation_status VARCHAR(20) NOT NULL,
    triggered_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.patrol_checkpoint_node (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    route_name VARCHAR(100) NOT NULL,
    sequence_order INTEGER NOT NULL,
    name VARCHAR(100) NOT NULL,
    latitude NUMERIC(10,7) NOT NULL,
    longitude NUMERIC(10,7) NOT NULL,
    geofence_radius_meters INTEGER NOT NULL,
    tag_type VARCHAR(20) NOT NULL,
    nfc_tag_uid VARCHAR(32),
    nfc_key_secret VARCHAR(64),
    last_known_tap_counter BIGINT NOT NULL,
    expected_offset_minutes INTEGER NOT NULL,
    allowed_grace_minutes INTEGER NOT NULL,
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.patrol_scan_audit (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    checkpoint_id BIGINT NOT NULL,
    guard_user_id BIGINT NOT NULL,
    shift_id BIGINT,
    scanned_at_device_boot_ms BIGINT NOT NULL,
    server_received_at TIMESTAMP NOT NULL,
    latitude NUMERIC(10,7) NOT NULL,
    longitude NUMERIC(10,7) NOT NULL,
    gps_accuracy_meters NUMERIC(6,2),
    is_mock_detected BOOLEAN NOT NULL,
    nfc_counter_verified BOOLEAN NOT NULL,
    ble_beacon_verified BOOLEAN NOT NULL,
    kinematic_speed_kmh NUMERIC(5,2),
    scan_validity_status VARCHAR(30) NOT NULL,
    rejection_reason VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS frontend_perf_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    page_name VARCHAR(255),
    lcp_ms DOUBLE PRECISION,
    target_lcp_ms DOUBLE PRECISION,
    fid_ms DOUBLE PRECISION,
    target_fid_ms DOUBLE PRECISION,
    cls_score DOUBLE PRECISION,
    target_cls DOUBLE PRECISION,
    ttfb_ms DOUBLE PRECISION,
    bundle_size_kb INTEGER,
    target_bundle_size_kb INTEGER,
    lighthouse_score INTEGER,
    lazy_load_enabled BOOLEAN,
    image_srcset_used BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS load_test_results (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    endpoint_path VARCHAR(255),
    concurrent_users INTEGER,
    requests_per_second INTEGER,
    p50_latency_ms DOUBLE PRECISION,
    p95_latency_ms DOUBLE PRECISION,
    p99_latency_ms DOUBLE PRECISION,
    target_p95_ms DOUBLE PRECISION,
    error_rate DOUBLE PRECISION,
    throughput_rps DOUBLE PRECISION,
    tool_used VARCHAR(255),
    duration_minutes INTEGER,
    sla_breached BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS synthetic_monitor_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    monitor_name VARCHAR(255),
    monitor_type VARCHAR(255),
    target_url VARCHAR(255),
    check_interval_min INTEGER,
    uptime_percent DOUBLE PRECISION,
    target_uptime_percent DOUBLE PRECISION,
    incident_count INTEGER,
    avg_response_ms DOUBLE PRECISION,
    ssl_cert_valid BOOLEAN,
    ssl_expiry_days INTEGER,
    alert_configured BOOLEAN,
    alert_channel VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.pet (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    owner_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    species VARCHAR(50) NOT NULL,
    breed VARCHAR(100),
    color VARCHAR(80),
    age_months INTEGER,
    weight_kg VARCHAR(255),
    microchip_id VARCHAR(50),
    is_vaccinated BOOLEAN NOT NULL,
    vaccine_expiry_date DATE,
    registration_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    image_url VARCHAR(500),
    notes TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.community_pins (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    author_name VARCHAR(120) NOT NULL,
    flat_number VARCHAR(30),
    category VARCHAR(40) NOT NULL,
    content VARCHAR(280) NOT NULL,
    image_url VARCHAR(500),
    external_link VARCHAR(500),
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    is_closed BOOLEAN NOT NULL,
    closed_at TIMESTAMP WITH TIME ZONE,
    likes_count INTEGER NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS dpdp_data_rights_requests (
    id BIGSERIAL PRIMARY KEY,
    resident_id BIGINT,
    community_id BIGINT,
    request_type VARCHAR(50),
    status VARCHAR(30),
    reason TEXT,
    requested_at TIMESTAMP WITH TIME ZONE,
    resolved_at TIMESTAMP WITH TIME ZONE,
    resolved_by BIGINT,
    resolution_notes TEXT,
    created_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS poll (
    id BIGSERIAL PRIMARY KEY,
    question VARCHAR(300) NOT NULL,
    description VARCHAR(1000),
    closes_on DATE,
    allow_multiple BOOLEAN,
    is_anonymous BOOLEAN,
    voting_mode VARCHAR(32) NOT NULL,
    exclude_defaulters_over_days INTEGER NOT NULL,
    owners_only BOOLEAN NOT NULL,
    created_by BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS poll_option (
    id BIGSERIAL PRIMARY KEY,
    text VARCHAR(500) NOT NULL,
    sort_order INTEGER,
    poll_id BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS poll_option_vote (
    id BIGSERIAL PRIMARY KEY,
    poll_id BIGINT NOT NULL,
    option_id BIGINT NOT NULL,
    voter_id BIGINT NOT NULL,
    flat_id BIGINT,
    weight_applied VARCHAR(255) NOT NULL,
    eligibility_snapshot VARCHAR(500),
    voted_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS consent_records (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    consent_purpose VARCHAR(50) NOT NULL,
    granted BOOLEAN NOT NULL,
    source_ip VARCHAR(50),
    collection_point VARCHAR(30),
    notice_version VARCHAR(20),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS data_deletion_request (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    community_id BIGINT,
    status VARCHAR(30) NOT NULL,
    reason VARCHAR(500),
    verification_token VARCHAR(100),
    verification_expiry TIMESTAMP,
    requested_at TIMESTAMP NOT NULL,
    processed_at TIMESTAMP,
    processed_by BIGINT,
    notes TEXT
);

CREATE TABLE IF NOT EXISTS data_retention_policy (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    data_category VARCHAR(60) NOT NULL,
    retention_period_days INTEGER NOT NULL,
    action_on_expiry VARCHAR(30) NOT NULL,
    is_active BOOLEAN NOT NULL,
    description VARCHAR(255),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS privacy_audit_log (
    id BIGSERIAL PRIMARY KEY,
    actor_id BIGINT,
    actor_role VARCHAR(100),
    action VARCHAR(80) NOT NULL,
    resource_type VARCHAR(60),
    resource_id VARCHAR(40),
    community_id BIGINT,
    reason VARCHAR(500),
    request_id VARCHAR(64),
    ip_address VARCHAR(50),
    timestamp TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS user_privacy_settings (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    show_phone_to_neighbours BOOLEAN NOT NULL,
    show_email_to_neighbours BOOLEAN NOT NULL,
    show_flat_in_directory BOOLEAN NOT NULL,
    show_family_members BOOLEAN NOT NULL,
    show_vehicle_in_directory BOOLEAN NOT NULL,
    emergency_contact_restricted BOOLEAN NOT NULL,
    allow_marketplace_contact BOOLEAN NOT NULL,
    allow_event_tagging BOOLEAN NOT NULL,
    activity_visibility VARCHAR(30) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS proc_amc_contract (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    contract_number VARCHAR(255) NOT NULL,
    vendor_name VARCHAR(255) NOT NULL,
    asset_category VARCHAR(255) NOT NULL,
    asset_identifier VARCHAR(255) NOT NULL,
    annual_value NUMERIC(19,4) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    warranty_expiry DATE,
    service_interval_days INTEGER NOT NULL,
    spare_part_threshold INTEGER,
    status VARCHAR(50) NOT NULL,
    renewal_alert_days INTEGER,
    contact_person VARCHAR(255),
    contact_phone VARCHAR(255),
    sla_response_hours VARCHAR(255),
    terms VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS proc_approval_workflow (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    invoice_id BIGINT NOT NULL,
    po_number VARCHAR(255),
    invoice_number VARCHAR(255),
    amount NUMERIC(19,4) NOT NULL,
    current_level VARCHAR(50) NOT NULL,
    status VARCHAR(50) NOT NULL,
    estate_manager_id VARCHAR(255),
    estate_manager_approved_at TIMESTAMP,
    estate_manager_remarks VARCHAR(255),
    treasurer_id VARCHAR(255),
    treasurer_approved_at TIMESTAMP,
    treasurer_remarks VARCHAR(255),
    secretary_id VARCHAR(255),
    secretary_approved_at TIMESTAMP,
    secretary_remarks VARCHAR(255),
    rejected_by VARCHAR(255),
    rejection_reason VARCHAR(255),
    rejected_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS proc_goods_receipt (
    id BIGSERIAL PRIMARY KEY,
    grn_number VARCHAR(255) NOT NULL,
    purchase_order_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    quantity_received INTEGER NOT NULL,
    quantity_rejected INTEGER,
    rejection_reason VARCHAR(255),
    received_value NUMERIC(19,4) NOT NULL,
    received_by VARCHAR(255),
    received_at TIMESTAMP,
    inspection_notes VARCHAR(255),
    status VARCHAR(50) NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS proc_maintenance_schedule (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    amc_contract_id BIGINT NOT NULL,
    asset_identifier VARCHAR(255) NOT NULL,
    scheduled_date DATE NOT NULL,
    status VARCHAR(50) NOT NULL,
    technician_name VARCHAR(255),
    technician_phone VARCHAR(255),
    completed_at TIMESTAMP,
    completion_notes VARCHAR(255),
    spare_parts_used INTEGER,
    spare_part_details VARCHAR(255),
    checklist_json VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS proc_po_line_item (
    id BIGSERIAL PRIMARY KEY,
    purchase_order_id BIGINT NOT NULL,
    item_description VARCHAR(255) NOT NULL,
    quantity INTEGER NOT NULL,
    unit_price NUMERIC(19,4) NOT NULL,
    unit VARCHAR(255),
    line_total NUMERIC(19,4)
);

CREATE TABLE IF NOT EXISTS proc_purchase_order (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    po_number VARCHAR(255) NOT NULL,
    vendor_name VARCHAR(255) NOT NULL,
    vendor_gstin VARCHAR(255),
    category VARCHAR(255) NOT NULL,
    total_amount NUMERIC(19,4) NOT NULL,
    gst_amount NUMERIC(19,4),
    net_payable NUMERIC(19,4),
    currency VARCHAR(255) NOT NULL,
    status VARCHAR(50) NOT NULL,
    description VARCHAR(255),
    expected_delivery_date DATE,
    raised_by VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS proc_vendor_invoice (
    id BIGSERIAL PRIMARY KEY,
    invoice_number VARCHAR(255) NOT NULL,
    purchase_order_id BIGINT NOT NULL,
    goods_receipt_id BIGINT,
    community_id BIGINT NOT NULL,
    invoice_amount NUMERIC(19,4) NOT NULL,
    gst_amount NUMERIC(19,4),
    tds_deducted NUMERIC(19,4),
    net_payable NUMERIC(19,4),
    invoice_date DATE,
    due_date DATE,
    vendor_bank_account VARCHAR(255),
    vendor_ifsc VARCHAR(255),
    status VARCHAR(50) NOT NULL,
    match_result VARCHAR(50),
    match_discrepancy VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS browser_memory_snapshots (
    id BIGSERIAL PRIMARY KEY,
    portal_name VARCHAR(255),
    user_id VARCHAR(255),
    browser_version VARCHAR(255),
    session_id VARCHAR(255),
    js_heap_used_mb BIGINT,
    js_heap_total_mb BIGINT,
    js_heap_limit_mb BIGINT,
    dom_node_count BIGINT,
    detached_dom_nodes BIGINT,
    event_listener_count BIGINT,
    websocket_connections BIGINT,
    websocket_messages_queued BIGINT,
    websocket_listeners_cleaned BOOLEAN,
    react_query_cache_entries BIGINT,
    react_query_stale_cache_entries BIGINT,
    react_component_mount_count BIGINT,
    react_component_unmount_missing BIGINT,
    primary_leak_source VARCHAR(50),
    session_duration_minutes BIGINT,
    memory_growth_rate_mb_per_hour BIGINT,
    health VARCHAR(50),
    snapshot_timestamp TIMESTAMP,
    heap_snapshot_summary VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS event_loop_snapshots (
    id BIGSERIAL PRIMARY KEY,
    service_id VARCHAR(255),
    service_name VARCHAR(255),
    node_version VARCHAR(255),
    event_loop_lag_ms DOUBLE PRECISION,
    event_loop_lag_p99_ms DOUBLE PRECISION,
    event_loop_utilization_percent BIGINT,
    active_handles BIGINT,
    active_requests BIGINT,
    heap_used_mb BIGINT,
    heap_total_mb BIGINT,
    external_mb BIGINT,
    array_buffers_mb BIGINT,
    rss_memory_mb BIGINT,
    blocking_cause VARCHAR(50),
    blocking_duration_ms BIGINT,
    blocking_stack_trace VARCHAR(255),
    worker_threads_active INTEGER,
    worker_threads_idle INTEGER,
    job_queue_depth BIGINT,
    health VARCHAR(50),
    snapshot_timestamp TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS gc_events (
    id BIGSERIAL PRIMARY KEY,
    service_id VARCHAR(255),
    service_name VARCHAR(255),
    jvm_version VARCHAR(255),
    collector VARCHAR(50),
    cause VARCHAR(50),
    pause_millis BIGINT,
    stop_the_world BOOLEAN,
    heap_before_mb BIGINT,
    heap_after_mb BIGINT,
    heap_max_mb BIGINT,
    eden_used_mb BIGINT,
    survivor_used_mb BIGINT,
    old_gen_used_mb BIGINT,
    metaspace_used_mb BIGINT,
    gc_thread_count INTEGER,
    allocation_rate_mb_per_sec BIGINT,
    promotion_rate_mb_per_sec BIGINT,
    event_timestamp TIMESTAMP,
    gc_log_snippet VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS profiling_recommendations (
    id BIGSERIAL PRIMARY KEY,
    service_id VARCHAR(255),
    domain VARCHAR(50),
    severity VARCHAR(50),
    title VARCHAR(255),
    description VARCHAR(2000),
    code_snippet VARCHAR(2000),
    status VARCHAR(50),
    estimated_impact VARCHAR(255),
    detected_at TIMESTAMP,
    resolved_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS thread_pool_snapshots (
    id BIGSERIAL PRIMARY KEY,
    service_id VARCHAR(255),
    service_name VARCHAR(255),
    pool_name VARCHAR(255),
    pool_type VARCHAR(50),
    core_pool_size INTEGER,
    max_pool_size INTEGER,
    active_threads INTEGER,
    queued_tasks INTEGER,
    queue_capacity INTEGER,
    completed_tasks BIGINT,
    rejected_tasks BIGINT,
    cpu_usage_percent DOUBLE PRECISION,
    avg_task_duration_ms BIGINT,
    p99_task_duration_ms BIGINT,
    health VARCHAR(50),
    virtual_threads_enabled BOOLEAN,
    virtual_thread_count INTEGER,
    snapshot_timestamp TIMESTAMP,
    thread_dump_snippet VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS community_flat (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    tower_block VARCHAR(50) NOT NULL,
    flat_number VARCHAR(50) NOT NULL,
    floor_number INTEGER,
    uds_sqft VARCHAR(255) NOT NULL,
    share_units INTEGER NOT NULL,
    verification_status VARCHAR(30) NOT NULL,
    verified_by BIGINT,
    verified_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS flat_dependent_member (
    id BIGSERIAL PRIMARY KEY,
    flat_id BIGINT NOT NULL,
    guardian_user_id BIGINT NOT NULL,
    full_name VARCHAR(150) NOT NULL,
    date_of_birth DATE NOT NULL,
    gender VARCHAR(20) NOT NULL,
    relationship VARCHAR(50) NOT NULL,
    is_parent_managed BOOLEAN NOT NULL,
    emergency_contact VARCHAR(20),
    blood_group VARCHAR(20),
    profile_pic_url TEXT,
    sports_eligible BOOLEAN,
    status VARCHAR(30) NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS flat_membership (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    flat_id BIGINT NOT NULL,
    resident_type VARCHAR(30) NOT NULL,
    relationship_to_flat VARCHAR(50),
    is_primary_resident BOOLEAN NOT NULL,
    app_access_status VARCHAR(30) NOT NULL,
    invite_phone VARCHAR(20),
    invited_by BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS retail_customers (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    email VARCHAR(120),
    phone VARCHAR(30),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS retail_orders (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(20) NOT NULL,
    order_type VARCHAR(10) NOT NULL,
    party_id BIGINT NOT NULL,
    order_date DATE NOT NULL,
    status VARCHAR(12) NOT NULL,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS retail_order_lines (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    qty INTEGER NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL
);

CREATE TABLE IF NOT EXISTS retail_products (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    emoji VARCHAR(10),
    category VARCHAR(60),
    unit_price NUMERIC(12,2) NOT NULL,
    reorder_level INTEGER NOT NULL,
    units_ordered INTEGER NOT NULL,
    units_sold INTEGER NOT NULL,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS retail_suppliers (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    contact_person VARCHAR(120),
    phone VARCHAR(30),
    email VARCHAR(120),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS anpr_event (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    plate_number VARCHAR(20) NOT NULL,
    vehicle_type VARCHAR(30),
    gate VARCHAR(100),
    direction VARCHAR(10) NOT NULL,
    timestamp TIMESTAMP NOT NULL,
    image_url VARCHAR(500),
    recognized BOOLEAN NOT NULL,
    owner_name VARCHAR(100),
    owner_flat VARCHAR(20),
    alert_type VARCHAR(50),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS safety_guard_shift (
    id BIGSERIAL PRIMARY KEY,
    guard_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    start_time TIMESTAMP NOT NULL,
    end_time TIMESTAMP,
    area VARCHAR(100),
    status VARCHAR(20) NOT NULL,
    checkpoints_completed INTEGER NOT NULL,
    total_checkpoints INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS user_location_consent (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    purpose VARCHAR(40) NOT NULL,
    is_granted BOOLEAN NOT NULL,
    consent_version VARCHAR(20) NOT NULL,
    client_ip VARCHAR(45),
    granted_at TIMESTAMP WITH TIME ZONE,
    expires_at TIMESTAMP WITH TIME ZONE,
    revoked_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS patrol_checkpoint (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    location VARCHAR(200),
    qr_code VARCHAR(200),
    sequence_order INTEGER,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS patrol_log (
    id BIGSERIAL PRIMARY KEY,
    guard_id BIGINT NOT NULL,
    checkpoint_id BIGINT NOT NULL,
    scanned_at TIMESTAMP NOT NULL,
    notes VARCHAR(500),
    community_id BIGINT NOT NULL,
    shift_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS school_bus_attendance_log (
    id BIGSERIAL PRIMARY KEY,
    child_id BIGINT NOT NULL,
    trip_date DATE NOT NULL,
    pickup_time TIMESTAMP,
    drop_time TIMESTAMP,
    attendance VARCHAR(20),
    bus_id BIGINT,
    driver_name VARCHAR(100),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS sp_amc_plans (
    id BIGSERIAL PRIMARY KEY,
    provider_id BIGINT NOT NULL,
    category_id BIGINT NOT NULL,
    name VARCHAR(255) NOT NULL,
    description TEXT,
    plan_type VARCHAR(255) NOT NULL,
    price NUMERIC(12,2) NOT NULL,
    visits_included INTEGER NOT NULL,
    duration_months INTEGER NOT NULL,
    terms TEXT,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sp_amc_subscriptions (
    id BIGSERIAL PRIMARY KEY,
    amc_plan_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    visits_remaining INTEGER NOT NULL,
    visits_used INTEGER NOT NULL,
    status VARCHAR(50) NOT NULL,
    amount_paid NUMERIC(12,2),
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sp_service_warranties (
    id BIGSERIAL PRIMARY KEY,
    work_order VARCHAR(255),
    warranty_period_days INTEGER NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    terms TEXT,
    status VARCHAR(50) NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS provider_service_offering (
    id BIGSERIAL PRIMARY KEY,
    provider_id BIGINT NOT NULL,
    category_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    base_price NUMERIC(12,2) NOT NULL,
    pricing_unit VARCHAR(20) NOT NULL,
    estimated_duration_minutes INTEGER,
    min_order_value NUMERIC(12,2),
    is_available BOOLEAN NOT NULL,
    custom_field_values jsonb,
    tags jsonb,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS service_category (
    id BIGSERIAL PRIMARY KEY,
    domain_id BIGINT NOT NULL,
    parent_category_id BIGINT,
    name VARCHAR(100) NOT NULL,
    slug VARCHAR(100) NOT NULL,
    icon VARCHAR(50),
    description TEXT,
    required_certifications jsonb,
    custom_fields jsonb,
    display_order INTEGER,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS service_domain (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    name VARCHAR(100) NOT NULL,
    slug VARCHAR(100) NOT NULL,
    icon VARCHAR(50),
    description TEXT,
    display_order INTEGER,
    active BOOLEAN NOT NULL,
    metadata jsonb,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS service_provider (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    vendor_id BIGINT,
    community_id BIGINT NOT NULL,
    provider_type VARCHAR(20) NOT NULL,
    business_name VARCHAR(200),
    phone VARCHAR(20),
    email VARCHAR(100),
    bio TEXT,
    profile_image_url VARCHAR(500),
    verification_status VARCHAR(20) NOT NULL,
    verified_credential_level VARCHAR(40),
    credentials_verified_at TIMESTAMP,
    avg_rating NUMERIC(3,2),
    total_jobs_completed INTEGER,
    service_areas jsonb,
    certifications jsonb,
    portfolio jsonb,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS service_request (
    id BIGSERIAL PRIMARY KEY,
    requester_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    category_id BIGINT NOT NULL,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    preferred_date DATE,
    preferred_time_slot VARCHAR(50),
    address TEXT,
    urgency VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    assigned_provider_id BIGINT,
    assigned_offering_id BIGINT,
    estimated_cost NUMERIC(12,2),
    actual_cost NUMERIC(12,2),
    custom_field_values jsonb,
    attachments jsonb,
    cancellation_reason TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS work_order (
    id BIGSERIAL PRIMARY KEY,
    service_request VARCHAR(255),
    provider_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    scheduled_start TIMESTAMP,
    scheduled_end TIMESTAMP,
    actual_start TIMESTAMP,
    actual_end TIMESTAMP,
    status VARCHAR(20) NOT NULL,
    notes TEXT,
    checklist_items jsonb,
    materials_used jsonb,
    before_photos jsonb,
    after_photos jsonb,
    resident_signoff BOOLEAN,
    resident_signoff_at TIMESTAMP,
    provider_signoff BOOLEAN,
    provider_signoff_at TIMESTAMP,
    invoice_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS sp_service_materials (
    id BIGSERIAL PRIMARY KEY,
    provider_id BIGINT NOT NULL,
    item_name VARCHAR(255) NOT NULL,
    item_code VARCHAR(255),
    unit_of_measure VARCHAR(255) NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    stock_quantity INTEGER NOT NULL,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sp_work_order_materials (
    id BIGSERIAL PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    material_id BIGINT NOT NULL,
    quantity INTEGER NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    total_price NUMERIC(12,2) NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sp_service_coupon (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(30) NOT NULL,
    discount_type VARCHAR(20) NOT NULL,
    discount_value NUMERIC(12,2) NOT NULL,
    min_order_value NUMERIC(12,2),
    max_discount_cap NUMERIC(12,2),
    valid_from DATE NOT NULL,
    valid_to DATE NOT NULL,
    is_active BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS sp_pricing_rule (
    id BIGSERIAL PRIMARY KEY,
    category_id BIGINT,
    rule_name VARCHAR(100) NOT NULL,
    urgency VARCHAR(50),
    multiplier NUMERIC(5,2) NOT NULL,
    flat_surcharge NUMERIC(12,2) NOT NULL,
    is_active BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS sp_service_quote (
    id BIGSERIAL PRIMARY KEY,
    service_request_id BIGINT NOT NULL,
    provider_id BIGINT NOT NULL,
    quoted_amount NUMERIC(12,2) NOT NULL,
    estimated_duration_minutes INTEGER,
    estimated_duration_days INTEGER,
    notes TEXT,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sp_service_reviews (
    id BIGSERIAL PRIMARY KEY,
    work_order VARCHAR(255),
    provider_id BIGINT NOT NULL,
    reviewer_id BIGINT NOT NULL,
    rating INTEGER NOT NULL,
    quality_rating INTEGER,
    punctuality_rating INTEGER,
    behavior_rating INTEGER,
    comment TEXT,
    provider_response TEXT,
    response_at TIMESTAMP,
    is_verified_resident BOOLEAN NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sp_provider_schedule (
    id BIGSERIAL PRIMARY KEY,
    provider_id BIGINT NOT NULL,
    day_of_week INTEGER NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    slot_duration_minutes INTEGER NOT NULL,
    buffer_time_minutes INTEGER NOT NULL,
    max_parallel_jobs INTEGER NOT NULL,
    is_active BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS sp_provider_time_off (
    id BIGSERIAL PRIMARY KEY,
    provider_id BIGINT NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    reason VARCHAR(255),
    is_approved BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_financial_audit (
    id BIGSERIAL PRIMARY KEY,
    cycle_id BIGINT NOT NULL,
    circle_id BIGINT NOT NULL,
    event_type VARCHAR(50) NOT NULL,
    actor_id BIGINT NOT NULL,
    description TEXT NOT NULL,
    metadata_json TEXT,
    prev_hash VARCHAR(64),
    curr_hash VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(80),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_circle (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    circle_name VARCHAR(150) NOT NULL,
    description TEXT,
    category_code VARCHAR(50) NOT NULL,
    privacy_type VARCHAR(30) NOT NULL,
    approval_required BOOLEAN NOT NULL,
    max_members INTEGER,
    allow_external_members BOOLEAN NOT NULL,
    max_external_members INTEGER,
    status VARCHAR(30) NOT NULL,
    timezone VARCHAR(50) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    deleted_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_contribution (
    id BIGSERIAL PRIMARY KEY,
    cycle_id BIGINT NOT NULL,
    member_user_id BIGINT NOT NULL,
    period_number INTEGER NOT NULL,
    expected_amount NUMERIC(14,2) NOT NULL,
    recorded_amount NUMERIC(14,2) NOT NULL,
    payment_status VARCHAR(20) NOT NULL,
    external_ref VARCHAR(150),
    receipt_url TEXT,
    notes TEXT,
    verified_by BIGINT,
    verified_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_cycle (
    id BIGSERIAL PRIMARY KEY,
    circle_id BIGINT NOT NULL,
    cycle_name VARCHAR(150) NOT NULL,
    contribution_amount NUMERIC(14,2) NOT NULL,
    frequency VARCHAR(20) NOT NULL,
    member_count INTEGER NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE,
    financial_mode VARCHAR(30) NOT NULL,
    legal_consent_ver VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_dispute (
    id BIGSERIAL PRIMARY KEY,
    circle_id BIGINT NOT NULL,
    cycle_id BIGINT,
    raised_by BIGINT NOT NULL,
    dispute_type VARCHAR(40) NOT NULL,
    title VARCHAR(200) NOT NULL,
    description TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    resolution_notes TEXT,
    resolved_by BIGINT,
    resolved_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_event (
    id BIGSERIAL PRIMARY KEY,
    circle_id BIGINT NOT NULL,
    event_name VARCHAR(200) NOT NULL,
    description TEXT,
    event_type VARCHAR(50) NOT NULL,
    start_time TIMESTAMP NOT NULL,
    end_time TIMESTAMP NOT NULL,
    timezone VARCHAR(50) NOT NULL,
    venue_type VARCHAR(30) NOT NULL,
    venue_address TEXT,
    host_user_id BIGINT,
    max_attendees INTEGER,
    recurrence_rule VARCHAR(30),
    status VARCHAR(30) NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_event_attendance (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    attendance_status VARCHAR(20) NOT NULL,
    marked_by BIGINT NOT NULL,
    marked_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_event_rsvp (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    response VARCHAR(20) NOT NULL,
    guest_count INTEGER NOT NULL,
    notes TEXT,
    gate_pass_code VARCHAR(20),
    gate_pass_generated_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_expense_share (
    id BIGSERIAL PRIMARY KEY,
    expense_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    share_amount NUMERIC(14,2) NOT NULL,
    settlement_status VARCHAR(20) NOT NULL,
    settled_at TIMESTAMP,
    settlement_ref VARCHAR(150),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_game_number_call (
    id BIGSERIAL PRIMARY KEY,
    room_id BIGINT NOT NULL,
    sequence_num INTEGER NOT NULL,
    called_number INTEGER NOT NULL,
    called_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_game_player (
    id BIGSERIAL PRIMARY KEY,
    room_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    joined_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_game_room (
    id BIGSERIAL PRIMARY KEY,
    circle_id BIGINT NOT NULL,
    room_name VARCHAR(150) NOT NULL,
    game_type VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    ticket_price NUMERIC(12,2) NOT NULL,
    max_players INTEGER,
    room_code VARCHAR(10),
    allow_guest_players BOOLEAN NOT NULL,
    created_by BIGINT NOT NULL,
    started_at TIMESTAMP,
    completed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_game_ticket (
    id BIGSERIAL PRIMARY KEY,
    room_id BIGINT NOT NULL,
    player_id BIGINT NOT NULL,
    ticket_matrix TEXT NOT NULL,
    ticket_hash VARCHAR(64) NOT NULL,
    generated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_game_winner (
    id BIGSERIAL PRIMARY KEY,
    room_id BIGINT NOT NULL,
    ticket_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    claim_type VARCHAR(40) NOT NULL,
    claim_status VARCHAR(30) NOT NULL,
    claimed_at TIMESTAMP NOT NULL,
    validated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_circle_invitation (
    id BIGSERIAL PRIMARY KEY,
    circle_id BIGINT NOT NULL,
    invited_user_id BIGINT,
    invited_phone VARCHAR(20),
    invite_token_hash VARCHAR(128) NOT NULL,
    status VARCHAR(20) NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_circle_join_request (
    id BIGSERIAL PRIMARY KEY,
    circle_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    request_message TEXT,
    status VARCHAR(20) NOT NULL,
    reviewed_by BIGINT,
    reviewed_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_circle_member (
    id BIGSERIAL PRIMARY KEY,
    circle_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    role_code VARCHAR(30) NOT NULL,
    membership_status VARCHAR(30) NOT NULL,
    is_external BOOLEAN NOT NULL,
    sponsor_user_id BIGINT,
    external_society_name VARCHAR(150),
    joined_at TIMESTAMP,
    approved_by BIGINT,
    approved_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_poll_option (
    id BIGSERIAL PRIMARY KEY,
    post_id BIGINT NOT NULL,
    option_text VARCHAR(255) NOT NULL,
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_poll_vote (
    id BIGSERIAL PRIMARY KEY,
    post_id BIGINT NOT NULL,
    option_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    voted_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_post (
    id BIGSERIAL PRIMARY KEY,
    circle_id BIGINT NOT NULL,
    author_user_id BIGINT NOT NULL,
    post_type VARCHAR(30) NOT NULL,
    title VARCHAR(200),
    content TEXT NOT NULL,
    attachment_url VARCHAR(255),
    is_pinned BOOLEAN NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_post_comment (
    id BIGSERIAL PRIMARY KEY,
    post_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    comment_text TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_rotation (
    id BIGSERIAL PRIMARY KEY,
    cycle_id BIGINT NOT NULL,
    beneficiary_user_id BIGINT NOT NULL,
    period_number INTEGER NOT NULL,
    rotation_status VARCHAR(20) NOT NULL,
    disbursed_at TIMESTAMP,
    external_payout_ref VARCHAR(150),
    payout_receipt_url TEXT
);

CREATE TABLE IF NOT EXISTS manacommunity.kitty_vendor_package (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    vendor_id BIGINT,
    category VARCHAR(50) NOT NULL,
    package_name VARCHAR(200) NOT NULL,
    description TEXT,
    price_range VARCHAR(100),
    contact_person VARCHAR(100),
    contact_phone VARCHAR(30),
    sample_menu TEXT,
    rating NUMERIC(3,2),
    is_active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sos_child_exit_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    child_name VARCHAR(255),
    child_age INTEGER,
    flat_number VARCHAR(255),
    requested_by VARCHAR(255),
    requested_by_role VARCHAR(255),
    primary_parent_only_lock BOOLEAN,
    override_attempted BOOLEAN,
    override_blocked BOOLEAN,
    override_attempted_by VARCHAR(255),
    ivr_triggered BOOLEAN,
    ivr_timeout_seconds INTEGER,
    ivr_answered BOOLEAN,
    ivr_called_number VARCHAR(255),
    backup_contact_triggered BOOLEAN,
    backup_contact_name VARCHAR(255),
    auto_alert_to_guard BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS sos_broadcast_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    emergency_type VARCHAR(50),
    affected_tower VARCHAR(255),
    residents_in_tower INTEGER,
    staff_in_tower INTEGER,
    active_visitors_in_tower INTEGER,
    total_targeted INTEGER,
    total_reached INTEGER,
    false_positives INTEGER,
    geo_fencing_accurate BOOLEAN,
    non_affected_tower_excluded BOOLEAN,
    non_affected_residents_wrongly_alerted INTEGER,
    broadcast_latency_ms INTEGER,
    channel_used VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS sos_panic_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    triggered_by VARCHAR(255),
    location VARCHAR(255),
    signal_strength VARCHAR(255),
    signal_bars INTEGER,
    primary_channel VARCHAR(50),
    fallback_channel VARCHAR(50),
    http_delivered BOOLEAN,
    http_latency_ms INTEGER,
    sms_fallback_triggered BOOLEAN,
    sms_delivered BOOLEAN,
    sms_latency_ms INTEGER,
    guard_tablet_silent_mode BOOLEAN,
    siren_override_triggered BOOLEAN,
    siren_audible BOOLEAN,
    total_recipients_targeted INTEGER,
    total_recipients_reached INTEGER,
    delivery_success_percent INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS sports_auction_bid (
    id BIGSERIAL PRIMARY KEY,
    config_id BIGINT,
    player_id BIGINT,
    team_id BIGINT,
    bid_amount BIGINT NOT NULL,
    increment_used INTEGER NOT NULL,
    is_rtm BOOLEAN,
    bid_by_user_id BIGINT,
    bid_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_auction_config (
    id BIGSERIAL PRIMARY KEY,
    sport_id BIGINT NOT NULL,
    community_id BIGINT,
    event_id BIGINT,
    season_name VARCHAR(100) NOT NULL,
    auction_format VARCHAR(30) NOT NULL,
    total_teams INTEGER NOT NULL,
    total_players INTEGER NOT NULL,
    budget_per_team BIGINT NOT NULL,
    base_price INTEGER NOT NULL,
    bid_increment_default INTEGER NOT NULL,
    bid_increment_threshold BIGINT NOT NULL,
    bid_increment_above INTEGER NOT NULL,
    bid_timer_seconds INTEGER NOT NULL,
    rtm_enabled BOOLEAN NOT NULL,
    unsold_rule VARCHAR(30) NOT NULL,
    status VARCHAR(20) NOT NULL,
    version BIGINT,
    created_by BIGINT,
    updated_by_user_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_auction_config_category (
    id BIGSERIAL PRIMARY KEY,
    config_id BIGINT NOT NULL,
    category_name VARCHAR(100) NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_auction_dispute_committee (
    id BIGSERIAL PRIMARY KEY,
    config_id BIGINT,
    member_name VARCHAR(100) NOT NULL,
    user_id BIGINT,
    role VARCHAR(30),
    added_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_auction_player (
    id BIGSERIAL PRIMARY KEY,
    config_id BIGINT,
    community_id BIGINT,
    user_id BIGINT,
    player_name VARCHAR(150) NOT NULL,
    category VARCHAR(50) NOT NULL,
    player_role VARCHAR(50),
    age INTEGER,
    base_price INTEGER NOT NULL,
    stats_json jsonb,
    queue_order INTEGER NOT NULL,
    rating INTEGER,
    status VARCHAR(20) NOT NULL,
    version BIGINT,
    assigned_team_id BIGINT,
    sold_price BIGINT,
    rtm_used BOOLEAN,
    sold_at TIMESTAMP,
    uploaded_at TIMESTAMP,
    innings INTEGER,
    best_bowling VARCHAR(20),
    cricheroes_id VARCHAR(100),
    cricheroes_url VARCHAR(500),
    verified_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_auction_session_log (
    id BIGSERIAL PRIMARY KEY,
    config_id BIGINT NOT NULL,
    action VARCHAR(50) NOT NULL,
    player_id BIGINT,
    team_id BIGINT,
    amount BIGINT,
    performed_by_user_id BIGINT,
    notes VARCHAR(2000),
    logged_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_auction_team (
    id BIGSERIAL PRIMARY KEY,
    config_id BIGINT,
    community_id BIGINT,
    team_name VARCHAR(100) NOT NULL,
    owner_name VARCHAR(100),
    owner_user_id BIGINT,
    captain_user_id BIGINT,
    event_id BIGINT,
    event_id BIGINT,
    color_hex VARCHAR(10),
    total_budget BIGINT NOT NULL,
    remaining_budget BIGINT NOT NULL,
    reserved_budget BIGINT NOT NULL,
    spent BIGINT NOT NULL,
    version BIGINT,
    captain_nomination BOOLEAN,
    captain_confirmation BOOLEAN,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_court (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    color VARCHAR(20),
    opening_time VARCHAR(20),
    closing_time VARCHAR(20),
    sport_type VARCHAR(50),
    surface_type VARCHAR(50),
    is_indoor BOOLEAN,
    has_lighting BOOLEAN,
    base_hourly_price VARCHAR(255),
    resident_discount_percent VARCHAR(255),
    pricing_rules TEXT,
    rules TEXT,
    is_active BOOLEAN,
    venue_id BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_event (
    id BIGSERIAL PRIMARY KEY,
    uuid UUID,
    name VARCHAR(150) NOT NULL,
    icon VARCHAR(10),
    min_age INTEGER NOT NULL,
    max_age INTEGER NOT NULL,
    min_players INTEGER,
    max_players INTEGER,
    gender VARCHAR(20),
    players_born DATE,
    active BOOLEAN NOT NULL,
    admin_approval_required BOOLEAN NOT NULL,
    mandatory_mixed_doubles BOOLEAN NOT NULL,
    allow_higher_age_category BOOLEAN NOT NULL,
    allow_multiple_categories BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP,
    sport_id BIGINT,
    community_id BIGINT,
    event_date_start DATE,
    event_date_end DATE,
    registration_date_start DATE,
    registration_date_end DATE,
    venue_id BIGINT,
    max_participants INTEGER,
    start_time VARCHAR(20),
    due_time VARCHAR(20),
    auction_status VARCHAR(20),
    tournament_type VARCHAR(50),
    created_by BIGINT,
    contact_name VARCHAR(100),
    contact_number VARCHAR(20),
    contact_email VARCHAR(150),
    other_contacts VARCHAR(1000),
    auction_enabled BOOLEAN,
    show_in_feed BOOLEAN,
    feed_post_policy VARCHAR(30),
    feed_post_stages VARCHAR(255),
    captain_nomination_open BOOLEAN NOT NULL,
    banner_image TEXT,
    tournament_level VARCHAR(50),
    description VARCHAR(2000),
    status VARCHAR(30),
    tournament_id BIGINT
);

CREATE TABLE IF NOT EXISTS sports_event_format (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    format VARCHAR(30) NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_event_registration (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT,
    community_id BIGINT,
    user_id BIGINT,
    family_member_id BIGINT,
    reviewed_by_user_id BIGINT,
    reviewed_at TIMESTAMP,
    category_id BIGINT,
    match_type VARCHAR(20),
    format_id BIGINT,
    partner_user_id BIGINT,
    partner_family_member_id BIGINT,
    status VARCHAR(20),
    player_name VARCHAR(150),
    email VARCHAR(150),
    relation VARCHAR(50),
    flat_number VARCHAR(30),
    age INTEGER,
    role VARCHAR(30),
    reject_reason VARCHAR(1000),
    partner_confirmation_status VARCHAR(50),
    partner_confirmed_at TIMESTAMP,
    partner_decline_reason VARCHAR(1000),
    captain_nomination BOOLEAN,
    captain_confirmation BOOLEAN,
    proposed_team_name VARCHAR(100),
    seed INTEGER,
    cricheroes_url VARCHAR(500),
    cricheroes_id VARCHAR(100),
    verified_at TIMESTAMP,
    registration_source VARCHAR(32),
    phone VARCHAR(50),
    external_response_id VARCHAR(255),
    external_form_id BIGINT,
    is_external_guest BOOLEAN,
    registered_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_event_sponsor (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT,
    tournament_id BIGINT,
    category VARCHAR(100) NOT NULL,
    name VARCHAR(100) NOT NULL,
    url VARCHAR(255),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_event_venue_config (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT,
    community_id BIGINT,
    venue_name VARCHAR(160),
    zones_json TEXT,
    facilities_json TEXT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_match_stream (
    id BIGSERIAL PRIMARY KEY,
    match_id BIGINT NOT NULL,
    status VARCHAR(50) NOT NULL,
    title VARCHAR(300),
    started_at TIMESTAMP,
    ended_at TIMESTAMP,
    viewer_peak INTEGER
);

CREATE TABLE IF NOT EXISTS sports_match_stream_camera (
    id BIGSERIAL PRIMARY KEY,
    stream_id BIGINT NOT NULL,
    label VARCHAR(100) NOT NULL,
    url VARCHAR(2048) NOT NULL,
    embed_url VARCHAR(2048) NOT NULL,
    platform VARCHAR(20) NOT NULL,
    is_active BOOLEAN NOT NULL,
    added_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_match_stream_message (
    id BIGSERIAL PRIMARY KEY,
    stream_id BIGINT NOT NULL,
    author_name VARCHAR(100) NOT NULL,
    text VARCHAR(500) NOT NULL,
    is_commentary BOOLEAN NOT NULL,
    posted_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_meta (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(50) NOT NULL,
    icon TEXT,
    icon_url TEXT,
    community_id BIGINT,
    community_id BIGINT,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_notification_scheduler (
    id BIGSERIAL PRIMARY KEY,
    event_id BIGINT NOT NULL,
    community_id BIGINT,
    tournament_id BIGINT,
    trigger_key VARCHAR(50),
    label VARCHAR(100) NOT NULL,
    offset_minutes INTEGER NOT NULL,
    enabled BOOLEAN NOT NULL,
    title VARCHAR(200) NOT NULL,
    body TEXT NOT NULL,
    recipients VARCHAR(500) NOT NULL,
    channels VARCHAR(200) NOT NULL,
    priority VARCHAR(20) NOT NULL,
    is_custom BOOLEAN NOT NULL,
    sent BOOLEAN NOT NULL,
    notify_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_player_category (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    category_type VARCHAR(50) NOT NULL,
    description VARCHAR(200),
    min_age INTEGER NOT NULL,
    max_age INTEGER NOT NULL,
    gender VARCHAR(20) NOT NULL,
    type VARCHAR(50) NOT NULL,
    community_id BIGINT
);

CREATE TABLE IF NOT EXISTS sports_player_ranking (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    sport_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    rank INTEGER,
    rating INTEGER,
    source VARCHAR(20) NOT NULL,
    season VARCHAR(20) NOT NULL,
    notes TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS sports_tournament (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(150) NOT NULL,
    max_participants INTEGER,
    description VARCHAR(2000),
    community_id BIGINT,
    event_date_start DATE,
    event_date_end DATE,
    registration_date_start DATE,
    registration_date_end DATE,
    start_time VARCHAR(20),
    due_time VARCHAR(20),
    banner_image TEXT,
    contact_name VARCHAR(100),
    contact_number VARCHAR(20),
    contact_email VARCHAR(150),
    other_contacts VARCHAR(5000),
    allow_admin_chat BOOLEAN,
    show_in_feed BOOLEAN,
    feed_post_policy VARCHAR(30),
    feed_post_stages VARCHAR(255),
    registration_status VARCHAR(20),
    created_by_user_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_tournament_announcement (
    id BIGSERIAL PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    title VARCHAR(150),
    content VARCHAR(2000) NOT NULL,
    icon VARCHAR(20),
    sort_order INTEGER,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_tournament_gallery_image (
    id BIGSERIAL PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    title VARCHAR(100),
    image_url TEXT,
    bg_color VARCHAR(20),
    icon VARCHAR(20),
    sort_order INTEGER,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_tournament_timeline_entry (
    id BIGSERIAL PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    entry_date DATE,
    date_label VARCHAR(60),
    title VARCHAR(150) NOT NULL,
    description VARCHAR(500),
    sort_order INTEGER,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_venue (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(150) NOT NULL,
    address VARCHAR(500),
    city VARCHAR(100),
    area VARCHAR(100),
    pin_code VARCHAR(10),
    map_link VARCHAR(1000),
    capacity INTEGER,
    venue_type VARCHAR(30),
    venue_category VARCHAR(50),
    opening_time VARCHAR(20),
    closing_time VARCHAR(20),
    contact_name VARCHAR(100),
    contact_number VARCHAR(20),
    contact_email VARCHAR(150),
    contact_title VARCHAR(100),
    sports TEXT,
    amenities TEXT,
    images TEXT,
    is_federated BOOLEAN,
    partner_communities TEXT,
    rating VARCHAR(255),
    review_count INTEGER,
    is_active BOOLEAN,
    vendor_id BIGINT,
    community_id BIGINT
);

CREATE TABLE IF NOT EXISTS sports_batting_performance (
    id BIGSERIAL PRIMARY KEY,
    innings_id BIGINT NOT NULL,
    player_id BIGINT NOT NULL,
    dismissal_type VARCHAR(50),
    dismissed_by_id BIGINT,
    fielder_id BIGINT,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_bowling_performance (
    id BIGSERIAL PRIMARY KEY,
    innings_id BIGINT NOT NULL,
    player_id BIGINT NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_group_team_standing (
    id BIGSERIAL PRIMARY KEY,
    group_id BIGINT,
    team_id BIGINT,
    seed_rank INTEGER,
    runs_for INTEGER,
    runs_against INTEGER,
    overs_for INTEGER,
    overs_against INTEGER
);

CREATE TABLE IF NOT EXISTS sports_match_ball_event (
    id BIGSERIAL PRIMARY KEY,
    match_id BIGINT NOT NULL,
    extras_type VARCHAR(255),
    dismissal_type VARCHAR(50),
    dismissed_player_id BIGINT,
    fielder_id BIGINT,
    batsman_id BIGINT NOT NULL,
    non_striker_id BIGINT,
    bowler_id BIGINT NOT NULL,
    commentary VARCHAR(255),
    command_id VARCHAR(255),
    created_by BIGINT,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_match_event (
    id BIGSERIAL PRIMARY KEY,
    match_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    player_id BIGINT,
    event_type VARCHAR(255) NOT NULL,
    period_number INTEGER NOT NULL,
    match_minute INTEGER,
    points_awarded INTEGER,
    description VARCHAR(255),
    secondary_player_id BIGINT,
    is_undone BOOLEAN,
    command_id VARCHAR(255),
    created_by BIGINT,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_match_innings (
    id BIGSERIAL PRIMARY KEY,
    match_result_id BIGINT NOT NULL,
    innings_number INTEGER NOT NULL,
    batting_team_id BIGINT NOT NULL,
    bowling_team_id BIGINT NOT NULL,
    extras_detail JSON,
    target INTEGER,
    run_rate NUMERIC(19,4),
    fall_of_wickets JSON,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_match_official (
    id BIGSERIAL PRIMARY KEY,
    match_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role VARCHAR(50) NOT NULL,
    assigned_by BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_match_period_score (
    id BIGSERIAL PRIMARY KEY,
    match_id BIGINT NOT NULL,
    period_number INTEGER NOT NULL,
    period_label VARCHAR(255),
    score_team_a INTEGER,
    score_team_b INTEGER,
    metadata TEXT,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_match_result (
    id BIGSERIAL PRIMARY KEY,
    match VARCHAR(255),
    result_type VARCHAR(50) NOT NULL,
    win_margin VARCHAR(255),
    toss_winner_team_id BIGINT,
    toss_decision VARCHAR(255),
    man_of_match_player_id BIGINT,
    best_batter_player_id BIGINT,
    best_bowler_player_id BIGINT,
    match_summary TEXT,
    umpires VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_player_match_stats (
    id BIGSERIAL PRIMARY KEY,
    match_id BIGINT NOT NULL,
    player_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    sport_type VARCHAR(255) NOT NULL,
    stats_json TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_player_tournament_stats (
    id BIGSERIAL PRIMARY KEY,
    tournament_config_id BIGINT NOT NULL,
    player_id BIGINT NOT NULL,
    best_bowling VARCHAR(255),
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_race_result (
    id BIGSERIAL PRIMARY KEY,
    match_id BIGINT NOT NULL,
    player_id BIGINT NOT NULL,
    team_id BIGINT,
    heat_number INTEGER,
    lane_number INTEGER,
    finish_time_millis BIGINT,
    formatted_time VARCHAR(255),
    race_status VARCHAR(50),
    overall_rank INTEGER,
    heat_rank INTEGER,
    personal_best_millis BIGINT,
    is_personal_best BOOLEAN,
    split_times TEXT,
    notes VARCHAR(255),
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_schedule_generation_log (
    id BIGSERIAL PRIMARY KEY,
    config_id BIGINT,
    event_id BIGINT,
    community_id BIGINT,
    generated_by BIGINT,
    action VARCHAR(50) NOT NULL,
    status VARCHAR(30) NOT NULL,
    tournament_type VARCHAR(50),
    total_teams INTEGER,
    total_matches INTEGER,
    total_groups INTEGER,
    venues_used VARCHAR(500),
    duration_ms BIGINT,
    error_message TEXT,
    request_snapshot TEXT,
    response_snapshot TEXT,
    ip_address VARCHAR(45),
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_scoring_command (
    command_id UUID PRIMARY KEY,
    match_id BIGINT NOT NULL,
    sequence_no BIGINT NOT NULL,
    command_type VARCHAR(50) NOT NULL,
    payload TEXT,
    response_snapshot TEXT,
    applied_by BIGINT,
    applied_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_scoring_config (
    id BIGSERIAL PRIMARY KEY,
    config_id BIGINT,
    sport_type VARCHAR(255) NOT NULL,
    periods_count INTEGER,
    points_to_win_period INTEGER,
    must_win_by_two BOOLEAN,
    periods_to_win INTEGER,
    period_duration_minutes INTEGER,
    has_overtime BOOLEAN,
    has_penalty_shootout BOOLEAN,
    tiebreak_points_to_win INTEGER,
    overs_per_innings INTEGER,
    max_overs_per_bowler INTEGER,
    balls_per_over INTEGER,
    break_duration_minutes INTEGER,
    target_score INTEGER,
    scoring_rules_json TEXT,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_scoring_correction (
    id BIGSERIAL PRIMARY KEY,
    match_id BIGINT NOT NULL,
    original_event_id BIGINT,
    correction_type VARCHAR(50) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    corrected_by BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_tournament_config (
    id BIGSERIAL PRIMARY KEY,
    tournament_name VARCHAR(255) NOT NULL,
    sport_id BIGINT,
    community_id BIGINT,
    event_id BIGINT,
    tournament_type VARCHAR(50) NOT NULL,
    total_teams INTEGER NOT NULL,
    number_of_groups INTEGER,
    teams_per_group INTEGER,
    teams_advancing_per_group INTEGER,
    third_place_match BOOLEAN,
    has_seeding BOOLEAN,
    seeding_order VARCHAR(255),
    byes_first_round_only BOOLEAN,
    show_byes_in_bracket BOOLEAN,
    limit_matches_per_day BOOLEAN,
    max_matches_per_day INTEGER,
    use_playoff_days BOOLEAN,
    playoff_days VARCHAR(255),
    venue_assign_type VARCHAR(255),
    playoff_round_timings_json TEXT,
    swiss_rounds INTEGER,
    start_date DATE NOT NULL,
    end_date DATE,
    match_duration_minutes INTEGER,
    break_between_matches_minutes INTEGER,
    venue_id BIGINT,
    points_for_win INTEGER,
    points_for_draw INTEGER,
    points_for_loss INTEGER,
    status VARCHAR(50) NOT NULL,
    created_by BIGINT,
    updated_by_user_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sports_tournament_group (
    id BIGSERIAL PRIMARY KEY,
    config_id BIGINT,
    group_name VARCHAR(255) NOT NULL,
    group_order INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS sports_tournament_match (
    id BIGSERIAL PRIMARY KEY,
    version BIGINT NOT NULL,
    config VARCHAR(255),
    community_id BIGINT,
    group_id BIGINT,
    round VARCHAR(50),
    round_number INTEGER,
    match_number INTEGER,
    bracket_slot INTEGER,
    team_a_id BIGINT,
    team_b_id BIGINT,
    placeholder_team_a VARCHAR(255),
    placeholder_team_b VARCHAR(255),
    winner_feed_from_match_a BIGINT,
    winner_feed_from_match_b BIGINT,
    winner_advances_to_match_id BIGINT,
    loser_sent_to_match_id BIGINT,
    stage_id BIGINT,
    schedule_version_id BIGINT,
    is_reserve_day_match BOOLEAN NOT NULL,
    postponed_from_match_id BIGINT,
    scheduled_at TIMESTAMP NOT NULL,
    duration_minutes INTEGER,
    venue_id BIGINT,
    court_id BIGINT,
    status VARCHAR(50) NOT NULL,
    score_team_a VARCHAR(255),
    score_team_b VARCHAR(255),
    winner_team_id BIGINT,
    winner_name VARCHAR(255),
    winner_side VARCHAR(255),
    result_type VARCHAR(50),
    win_margin VARCHAR(255),
    toss_winner_team_id BIGINT,
    toss_decision VARCHAR(255),
    man_of_match_id BIGINT,
    match_summary TEXT,
    umpires VARCHAR(255),
    started_at TIMESTAMP,
    completed_at TIMESTAMP,
    match_notes VARCHAR(255),
    match_config_override_json TEXT,
    show_in_feed BOOLEAN,
    post_to_feed BOOLEAN,
    feed_result_post_id BIGINT,
    swiss_round_number INTEGER,
    reminder_sent BOOLEAN NOT NULL,
    reminder_sent_at TIMESTAMP,
    scorer_user_id BIGINT,
    scorer_fencing_token BIGINT NOT NULL,
    scorer_lease_expires_at TIMESTAMP,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS advance_installments (
    id BIGSERIAL PRIMARY KEY,
    installment_number INTEGER,
    amount DOUBLE PRECISION,
    due_date DATE,
    payroll_month VARCHAR(255),
    deducted_at TIMESTAMP,
    balance_after_deduction DOUBLE PRECISION,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS staff_attendance_punches (
    id BIGSERIAL PRIMARY KEY,
    staff_code VARCHAR(255) NOT NULL,
    contract_id BIGINT,
    employer_flat_number VARCHAR(255),
    punch_time VARCHAR(50) NOT NULL,
    gate_id VARCHAR(255),
    verified_by VARCHAR(255),
    duration_minutes BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS domestic_staff_profiles (
    id BIGSERIAL PRIMARY KEY,
    full_name VARCHAR(255),
    phone VARCHAR(255),
    phone_number VARCHAR(255),
    aadhaar_masked VARCHAR(255),
    aadhaar_last_four VARCHAR(255),
    photo_url VARCHAR(255),
    total_employers INTEGER,
    gate_pass_id VARCHAR(255),
    gate_pass_number VARCHAR(255),
    preferred_language VARCHAR(255),
    joined_date DATE,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS employer_contracts (
    id BIGSERIAL PRIMARY KEY,
    employer_tower_name VARCHAR(255) NOT NULL,
    cycle_start_day VARCHAR(50) NOT NULL,
    monthly_salary DOUBLE PRECISION,
    daily_rate DOUBLE PRECISION,
    paid_leaves_per_month INTEGER,
    contract_start_date DATE,
    start_date DATE,
    contract_end_date DATE,
    end_date DATE,
    termination_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS payroll_ledgers (
    id BIGSERIAL PRIMARY KEY,
    payroll_month VARCHAR(255),
    cycle_start_date DATE,
    cycle_end_date DATE,
    total_days_in_cycle INTEGER,
    days_present INTEGER,
    days_absent INTEGER,
    half_days INTEGER,
    paid_leaves INTEGER,
    weekly_offs INTEGER,
    unpaid_leaves INTEGER,
    gross_salary DOUBLE PRECISION,
    attendance_deduction DOUBLE PRECISION,
    advance_deduction DOUBLE PRECISION,
    bonus_amount DOUBLE PRECISION,
    net_payable DOUBLE PRECISION,
    payment_mode VARCHAR(255),
    payment_reference VARCHAR(255),
    receipt_url VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS salary_advances (
    id BIGSERIAL PRIMARY KEY,
    principal_amount DOUBLE PRECISION,
    total_installments INTEGER,
    emi_amount DOUBLE PRECISION,
    installments_paid INTEGER,
    amount_repaid DOUBLE PRECISION,
    outstanding_balance DOUBLE PRECISION,
    upi_transaction_id VARCHAR(255),
    disbursed_at TIMESTAMP,
    first_emi_date DATE,
    last_emi_date DATE,
    settlement_amount DOUBLE PRECISION,
    termination_date DATE,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.stored_file (
    id BIGSERIAL PRIMARY KEY,
    filename VARCHAR(255) NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    size_bytes BIGINT NOT NULL,
    data BYTEA NOT NULL,
    uploaded_by BIGINT,
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS gate_entry_audit (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    device_id VARCHAR(100) NOT NULL,
    local_seq BIGINT,
    client_mutation_id VARCHAR(100) NOT NULL,
    entity_type VARCHAR(50) NOT NULL,
    entity_id BIGINT,
    pass_code VARCHAR(100),
    pass_nonce VARCHAR(128),
    gate_name VARCHAR(100),
    guard_user_id BIGINT,
    occurred_at TIMESTAMP NOT NULL,
    reconciled_at TIMESTAMP NOT NULL,
    sync_status VARCHAR(30) NOT NULL,
    offline_override BOOLEAN NOT NULL,
    conflict_reason VARCHAR(500),
    device_signature VARCHAR(128),
    resolved BOOLEAN NOT NULL,
    resolved_by BIGINT,
    resolved_at TIMESTAMP,
    resolution_note VARCHAR(500)
);

CREATE TABLE IF NOT EXISTS gate_offline_device (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    device_id VARCHAR(100) NOT NULL,
    gate_name VARCHAR(100) NOT NULL,
    signing_secret VARCHAR(255) NOT NULL,
    status VARCHAR(20) NOT NULL,
    last_seq BIGINT NOT NULL,
    roster_version BIGINT NOT NULL,
    last_seen_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS sync_change_logs (
    id BIGSERIAL PRIMARY KEY,
    entity_type VARCHAR(50) NOT NULL,
    entity_id BIGINT,
    community_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    operation VARCHAR(20) NOT NULL,
    payload_json TEXT NOT NULL,
    client_mutation_id VARCHAR(100) NOT NULL,
    device_id VARCHAR(100),
    local_seq BIGINT,
    pass_nonce VARCHAR(128),
    conflict_reason VARCHAR(500),
    offline_override BOOLEAN NOT NULL,
    client_timestamp TIMESTAMP NOT NULL,
    server_timestamp TIMESTAMP NOT NULL,
    version BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL
);

CREATE TABLE IF NOT EXISTS sync_checkpoints (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    device_id VARCHAR(100) NOT NULL,
    last_synced_change_id BIGINT NOT NULL,
    last_synced_seq BIGINT NOT NULL,
    device_status VARCHAR(20) NOT NULL,
    last_sync_timestamp TIMESTAMP NOT NULL,
    client_app_version VARCHAR(50),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS move_out_sagas (
    id BIGSERIAL PRIMARY KEY,
    tenant_record_id BIGINT,
    flat_number VARCHAR(255),
    tower_name VARCHAR(255),
    overall_status VARCHAR(50),
    dues_verification VARCHAR(50),
    pending_amount DOUBLE PRECISION,
    dues_checked_at TIMESTAMP,
    app_access_revocation VARCHAR(50),
    guest_passes_revoked INTEGER,
    access_revoked_at TIMESTAMP,
    rfid_deactivation VARCHAR(50),
    tags_deactivated INTEGER,
    total_tags INTEGER,
    rfid_deactivated_at TIMESTAMP,
    daily_help_unlinking VARCHAR(50),
    helps_unlinked INTEGER,
    helps_unlinked_at TIMESTAMP,
    gate_pass_issuance VARCHAR(50),
    gate_pass_number VARCHAR(255),
    gate_pass_issued_at TIMESTAMP,
    audit_preservation VARCHAR(50),
    audit_records_archived INTEGER,
    audit_preserved_at TIMESTAMP,
    failed_step VARCHAR(255),
    failure_reason VARCHAR(255),
    compensation_log VARCHAR(255),
    completed_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS move_slots (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    tower_name VARCHAR(255),
    slot_date DATE,
    start_time TIME,
    end_time TIME,
    slot_type VARCHAR(50),
    flat_number VARCHAR(255),
    tenant_record_id BIGINT,
    service_elevator_id VARCHAR(255),
    gate_pass_issued BOOLEAN,
    gate_pass_number VARCHAR(255),
    status VARCHAR(50),
    vehicle_number VARCHAR(255),
    vehicle_type VARCHAR(255),
    driver_name VARCHAR(255),
    driver_phone VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS tenant_documents (
    id BIGSERIAL PRIMARY KEY,
    tenant_record_id BIGINT,
    document_type VARCHAR(50),
    original_file_name VARCHAR(255),
    encrypted_storage_path VARCHAR(255),
    watermarked_preview_path VARCHAR(255),
    encryption_key_ref VARCHAR(255),
    verification_status VARCHAR(50),
    ocr_extracted_data VARCHAR(255),
    ocr_confidence_score DOUBLE PRECISION,
    ocr_processed_at TIMESTAMP,
    verifier_remarks VARCHAR(255),
    verified_by VARCHAR(255),
    verified_at TIMESTAMP,
    document_expiry_date DATE,
    expiry_reminder_sent BOOLEAN,
    expiry_reminder_date DATE,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS tenant_records (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT,
    flat_number VARCHAR(255),
    tower_name VARCHAR(255),
    tenant_name VARCHAR(255),
    tenant_phone VARCHAR(255),
    tenant_email VARCHAR(255),
    owner_id BIGINT,
    status VARCHAR(50),
    move_in_date DATE,
    move_out_date DATE,
    lease_start_date DATE,
    lease_end_date DATE,
    app_access_active BOOLEAN,
    active_rfid_tags INTEGER,
    linked_daily_helps INTEGER,
    pending_dues DOUBLE PRECISION,
    kyc_status VARCHAR(50),
    move_in_slot_id VARCHAR(255),
    move_out_slot_id VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS kyc_document_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    document_type VARCHAR(50),
    file_name VARCHAR(255),
    file_size_bytes BIGINT,
    max_allowed_size_bytes BIGINT,
    file_size_valid BOOLEAN,
    ocr_extracted BOOLEAN,
    ocr_accuracy_percent DOUBLE PRECISION,
    ocr_extracted_name VARCHAR(255),
    actual_name VARCHAR(255),
    watermark_applied BOOLEAN,
    watermark_text VARCHAR(255),
    management_preview_restricted BOOLEAN,
    lease_expiry_reminder_sent BOOLEAN,
    lease_expiry_date VARCHAR(255),
    reminder_days_before INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS move_out_revocation_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    flat_number VARCHAR(255),
    tenant_name VARCHAR(255),
    app_access_revoked BOOLEAN,
    guest_passcodes_invalidated BOOLEAN,
    active_passcodes_before_move_out INTEGER,
    active_passcodes_after_move_out INTEGER,
    rfid_stickers_deactivated BOOLEAN,
    daily_help_unlinked BOOLEAN,
    gate_pass_blocked BOOLEAN,
    maintenance_dues_pending BOOLEAN,
    pending_dues_amount DOUBLE PRECISION,
    revocation_delay_ms INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS service_lift_slot_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    tower_name VARCHAR(255),
    max_move_ins_per_day INTEGER,
    current_bookings INTEGER,
    requested_slot VARCHAR(255),
    freight_elevator_window VARCHAR(255),
    booking_accepted BOOLEAN,
    overlap_detected BOOLEAN,
    overlap_with VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS ta_api_contract_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_suite_code VARCHAR(255),
    test_suite_name VARCHAR(255),
    framework VARCHAR(50),
    layer VARCHAR(50),
    service_name VARCHAR(255),
    endpoint_or_topic VARCHAR(255),
    http_method VARCHAR(255),
    total_assertions INTEGER,
    passed_assertions INTEGER,
    failed_assertions INTEGER,
    execution_time_ms BIGINT,
    contract_test_enabled BOOLEAN,
    consumer_service VARCHAR(255),
    provider_service VARCHAR(255),
    schema_breaking_change BOOLEAN,
    breaking_change_description VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS ta_hardware_simulator_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_suite_code VARCHAR(255),
    test_suite_name VARCHAR(255),
    simulator_type VARCHAR(50),
    simulator_language VARCHAR(255),
    concurrent_devices INTEGER,
    payloads_per_second INTEGER,
    test_duration_seconds BIGINT,
    total_payloads_sent BIGINT,
    total_payloads_processed BIGINT,
    dropped_payloads BIGINT,
    drop_rate_percent DOUBLE PRECISION,
    p50_latency_ms INTEGER,
    p95_latency_ms INTEGER,
    p99_latency_ms INTEGER,
    max_latency_ms INTEGER,
    staging_environment BOOLEAN,
    protocol_used VARCHAR(255),
    peak_memory_mb BIGINT,
    peak_cpu_percent DOUBLE PRECISION,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS ta_mobile_ui_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_suite_code VARCHAR(255),
    test_suite_name VARCHAR(255),
    framework VARCHAR(50),
    platform VARCHAR(50),
    flow_description VARCHAR(255),
    device_model VARCHAR(255),
    os_version VARCHAR(255),
    mock_location_injected BOOLEAN,
    mock_location_coordinates VARCHAR(255),
    mock_camera_injected BOOLEAN,
    mock_camera_image_path VARCHAR(255),
    total_steps INTEGER,
    completed_steps INTEGER,
    execution_time_ms BIGINT,
    screenshots_capured INTEGER,
    video_recorded BOOLEAN,
    push_notification_verified BOOLEAN,
    cross_app_flow_tested BOOLEAN,
    guard_app_action VARCHAR(255),
    resident_app_action VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS transaction_escrow (
    id BIGSERIAL PRIMARY KEY,
    escrow_id VARCHAR(64) NOT NULL,
    intent_id VARCHAR(64) NOT NULL,
    held_amount NUMERIC(14,2) NOT NULL,
    released_amount NUMERIC(14,2),
    refunded_amount NUMERIC(14,2),
    release_condition VARCHAR(32) NOT NULL,
    verification_code VARCHAR(32),
    status VARCHAR(32) NOT NULL,
    payee_id BIGINT,
    payee_type VARCHAR(32),
    verified_by VARCHAR(100),
    release_notes VARCHAR(255),
    created_at TIMESTAMP NOT NULL,
    released_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS transaction_reconciliation_log (
    id BIGSERIAL PRIMARY KEY,
    recon_id VARCHAR(64) NOT NULL,
    recon_date DATE NOT NULL,
    community_id BIGINT,
    total_transactions INTEGER,
    matched_count INTEGER,
    mismatched_count INTEGER,
    auto_resolved_count INTEGER,
    status VARCHAR(32) NOT NULL,
    discrepancies_json jsonb,
    executed_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS transaction_settlement (
    id BIGSERIAL PRIMARY KEY,
    settlement_id VARCHAR(64) NOT NULL,
    batch_id VARCHAR(64),
    intent_id VARCHAR(64) NOT NULL,
    payee_id BIGINT NOT NULL,
    payee_type VARCHAR(32) NOT NULL,
    payee_account VARCHAR(64),
    gross_amount NUMERIC(14,2) NOT NULL,
    commission_amount NUMERIC(14,2),
    tds_amount NUMERIC(14,2),
    net_payout_amount NUMERIC(14,2) NOT NULL,
    status VARCHAR(32) NOT NULL,
    payout_reference VARCHAR(100),
    journal_entry_number VARCHAR(64),
    created_at TIMESTAMP NOT NULL,
    settled_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.community_trip (
    id VARCHAR(50) PRIMARY KEY,
    community_id BIGINT,
    organizer_user_id BIGINT,
    title VARCHAR(200) NOT NULL,
    category VARCHAR(50) NOT NULL,
    destination VARCHAR(200) NOT NULL,
    departure_date VARCHAR(100) NOT NULL,
    departure_point VARCHAR(200) NOT NULL,
    duration VARCHAR(100),
    total_seats INTEGER NOT NULL,
    booked_seats INTEGER NOT NULL,
    price_per_person NUMERIC(10,2) NOT NULL,
    host_name VARCHAR(150),
    host_flat VARCHAR(50),
    transport VARCHAR(100),
    flight_origin_iata VARCHAR(3),
    flight_dest_iata VARCHAR(3),
    group_pnr VARCHAR(20),
    fare_per_person NUMERIC(10,2),
    status VARCHAR(30) NOT NULL,
    description TEXT,
    highlights TEXT,
    includes TEXT,
    excludes TEXT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.community_trip_booking (
    id VARCHAR(50) PRIMARY KEY,
    trip_id VARCHAR(50) NOT NULL,
    user_id BIGINT,
    trip_title VARCHAR(200) NOT NULL,
    destination VARCHAR(200) NOT NULL,
    departure_date VARCHAR(100) NOT NULL,
    participant_count INTEGER NOT NULL,
    passengers_json TEXT,
    selected_pickup_point VARCHAR(200),
    selected_room_type VARCHAR(100),
    total_amount NUMERIC(10,2) NOT NULL,
    status VARCHAR(30) NOT NULL,
    boarding_pass_qr VARCHAR(150),
    host_name VARCHAR(150),
    booked_at TIMESTAMP NOT NULL,
    checked_in BOOLEAN NOT NULL,
    checked_in_at TIMESTAMP,
    payment_order_id BIGINT,
    payment_status VARCHAR(30)
);

CREATE TABLE IF NOT EXISTS manacommunity.trip_p2p_collect_request (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    trip_id VARCHAR(50) NOT NULL,
    creditor_user_id BIGINT NOT NULL,
    debtor_user_id BIGINT NOT NULL,
    amount NUMERIC(14,2) NOT NULL,
    upi_vpa VARCHAR(100),
    status VARCHAR(30) NOT NULL,
    razorpay_payment_id VARCHAR(100),
    razorpay_order_id VARCHAR(100),
    description VARCHAR(255),
    initiated_at TIMESTAMP,
    settled_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.trip_budget (
    trip_id VARCHAR(50) PRIMARY KEY,
    estimated_paise BIGINT NOT NULL,
    currency VARCHAR(10) NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.trip_expense (
    id BIGSERIAL PRIMARY KEY,
    trip_id VARCHAR(50) NOT NULL,
    category_code VARCHAR(30) NOT NULL,
    description VARCHAR(255) NOT NULL,
    total_paise BIGINT NOT NULL,
    currency VARCHAR(10) NOT NULL,
    paid_by_user_id BIGINT NOT NULL,
    expense_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    split_method VARCHAR(20),
    receipt_url VARCHAR(1000),
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.trip_expense_participant (
    id BIGSERIAL PRIMARY KEY,
    expense_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    weight BIGINT NOT NULL,
    quantity BIGINT NOT NULL,
    percentage_bp BIGINT NOT NULL,
    exact_paise BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.trip_expense_split (
    id BIGSERIAL PRIMARY KEY,
    expense_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    share_paise BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.trip_my_money_pref (
    id BIGSERIAL PRIMARY KEY,
    trip_id VARCHAR(50) NOT NULL,
    user_id BIGINT NOT NULL,
    mode VARCHAR(20) NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.trip_settlement_payment (
    id BIGSERIAL PRIMARY KEY,
    trip_id VARCHAR(50) NOT NULL,
    from_user_id BIGINT NOT NULL,
    to_user_id BIGINT NOT NULL,
    amount_paise BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    method VARCHAR(30),
    reference VARCHAR(100),
    created_at TIMESTAMP NOT NULL,
    confirmed_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS app_user (
    id BIGSERIAL PRIMARY KEY,
    organization_id BIGINT,
    full_name VARCHAR(100) NOT NULL,
    email VARCHAR(120) NOT NULL,
    phone VARCHAR(15) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    date_of_birth DATE NOT NULL,
    gender VARCHAR(10) NOT NULL,
    profile_pic_url TEXT,
    role VARCHAR(255) NOT NULL,
    role_id BIGINT,
    role_changed_at TIMESTAMP,
    role_changed_by BIGINT,
    kyc_status VARCHAR(20) NOT NULL,
    govt_id_type VARCHAR(20),
    govt_id_number VARCHAR(255),
    flat_no VARCHAR(20),
    block VARCHAR(20),
    employee_id VARCHAR(50),
    tower VARCHAR(30),
    resident_type VARCHAR(30),
    occupancy_status VARCHAR(30),
    community_id BIGINT,
    is_active BOOLEAN NOT NULL,
    notify_email BOOLEAN,
    notify_sms BOOLEAN,
    notify_whatsapp BOOLEAN,
    notify_push BOOLEAN,
    failed_login_attempts INTEGER NOT NULL,
    locked_until TIMESTAMP,
    token_invalidated_before TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS family_members (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT,
    community_id BIGINT,
    name VARCHAR(150) NOT NULL,
    relation VARCHAR(60),
    age INTEGER,
    gender VARCHAR(20),
    dob VARCHAR(50),
    phone VARCHAR(50),
    email VARCHAR(100),
    blood_group VARCHAR(20),
    gothram VARCHAR(100),
    emergency_contact BOOLEAN,
    is_devotee BOOLEAN,
    avatar TEXT,
    notes TEXT,
    status VARCHAR(30),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS menu_items (
    id BIGSERIAL PRIMARY KEY,
    menu_key VARCHAR(50) NOT NULL,
    label VARCHAR(100) NOT NULL,
    icon VARCHAR(50),
    route_path VARCHAR(255),
    parent_id BIGINT,
    sort_order INTEGER NOT NULL,
    is_active BOOLEAN NOT NULL,
    permission_key VARCHAR(100),
    community_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS menu_role_permission (
    id BIGSERIAL PRIMARY KEY,
    role_id BIGINT NOT NULL,
    menu_id BIGINT NOT NULL,
    can_view BOOLEAN NOT NULL,
    can_add BOOLEAN NOT NULL,
    can_update BOOLEAN NOT NULL,
    can_delete BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS user_profile (
    id BIGSERIAL PRIMARY KEY,
    "user" VARCHAR(255),
    bio VARCHAR(1000),
    cover_pic_url VARCHAR(255),
    skills VARCHAR(1000),
    posts_count INTEGER,
    connections_count INTEGER,
    events_attended_count INTEGER,
    items_sold_count INTEGER,
    jobs_posted_count INTEGER,
    sports_played_count INTEGER,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS user_sessions (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    session_id VARCHAR(64) NOT NULL,
    ip_address VARCHAR(64),
    user_agent VARCHAR(400),
    device VARCHAR(40),
    browser VARCHAR(40),
    login_at TIMESTAMP NOT NULL,
    last_activity_at TIMESTAMP,
    logout_at TIMESTAMP,
    status VARCHAR(20) NOT NULL,
    correlation_id VARCHAR(64)
);

CREATE TABLE IF NOT EXISTS smart_meter_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    meter_type VARCHAR(50),
    flat_number VARCHAR(255),
    current_balance DOUBLE PRECISION,
    auto_cutoff_threshold DOUBLE PRECISION,
    auto_cutoff_triggered BOOLEAN,
    reading_interval_minutes INTEGER,
    out_of_order_readings INTEGER,
    readings_reordered BOOLEAN,
    tariff_source VARCHAR(50),
    tariff_rate_per_unit DOUBLE PRECISION,
    dg_tariff_rate_per_unit DOUBLE PRECISION,
    tariff_switch_correct BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS tanker_patrol_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    verification_type VARCHAR(50),
    guard_name VARCHAR(255),
    checkpoint_name VARCHAR(255),
    scanned_latitude DOUBLE PRECISION,
    scanned_longitude DOUBLE PRECISION,
    expected_latitude DOUBLE PRECISION,
    expected_longitude DOUBLE PRECISION,
    gps_deviation_meters DOUBLE PRECISION,
    gps_spoof_detected BOOLEAN,
    tanker_vendor VARCHAR(255),
    entry_weight_kg DOUBLE PRECISION,
    exit_weight_kg DOUBLE PRECISION,
    delivered_liters DOUBLE PRECISION,
    invoiced_liters DOUBLE PRECISION,
    volume_variance_percent DOUBLE PRECISION,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vendor_inventory_batch (
    id BIGSERIAL PRIMARY KEY,
    variant_id BIGINT NOT NULL,
    batch_number VARCHAR(60) NOT NULL,
    manufacturing_date DATE,
    expiry_date DATE,
    received_qty INTEGER NOT NULL,
    remaining_qty INTEGER NOT NULL,
    status VARCHAR(30) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vendor_product (
    id BIGSERIAL PRIMARY KEY,
    community_id BIGINT NOT NULL,
    vendor_user_id BIGINT NOT NULL,
    vms_vendor_id BIGINT,
    name VARCHAR(200) NOT NULL,
    product_code VARCHAR(60),
    product_type VARCHAR(30) NOT NULL,
    category VARCHAR(80) NOT NULL,
    sub_category VARCHAR(80),
    commerce_category_id BIGINT,
    brand VARCHAR(120),
    description TEXT,
    hsn_code VARCHAR(30),
    gst_rate NUMERIC(5,2),
    status VARCHAR(30) NOT NULL,
    image_url VARCHAR(255),
    additional_images TEXT,
    community_only BOOLEAN NOT NULL,
    weight_grams INTEGER,
    dimensions_cm VARCHAR(60),
    tags TEXT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vendor_product_inventory (
    id BIGSERIAL PRIMARY KEY,
    variant VARCHAR(255),
    available_qty INTEGER NOT NULL,
    reserved_qty INTEGER NOT NULL,
    committed_qty INTEGER NOT NULL,
    allocated_qty INTEGER NOT NULL,
    picked_qty INTEGER NOT NULL,
    dispatched_qty INTEGER NOT NULL,
    delivered_qty INTEGER NOT NULL,
    damaged_qty INTEGER NOT NULL,
    version BIGINT NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vendor_product_variant (
    id BIGSERIAL PRIMARY KEY,
    product_id BIGINT NOT NULL,
    variant_name VARCHAR(120) NOT NULL,
    sku VARCHAR(80) NOT NULL,
    barcode VARCHAR(80),
    pack_size VARCHAR(50) NOT NULL,
    unit_of_measure VARCHAR(30),
    mrp NUMERIC(12,2) NOT NULL,
    vendor_cost NUMERIC(12,2) NOT NULL,
    default_community_price NUMERIC(12,2) NOT NULL,
    member_price NUMERIC(19,4),
    bulk_min_qty INTEGER,
    bulk_price NUMERIC(19,4),
    promotional_price NUMERIC(19,4),
    promotional_end_date DATE,
    festival_tag VARCHAR(60),
    festival_price NUMERIC(19,4),
    is_active BOOLEAN NOT NULL,
    inventory VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vms_ai_predictions (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    prediction_type VARCHAR(50) NOT NULL,
    predicted_value NUMERIC(14,4),
    actual_value NUMERIC(14,4),
    confidence_score NUMERIC(5,4),
    model_version VARCHAR(50),
    input_features TEXT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_ai_recommendations (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    vendor_id BIGINT NOT NULL,
    service_id BIGINT,
    recommendation_type VARCHAR(50) NOT NULL,
    confidence_score NUMERIC(5,4),
    reason VARCHAR(500),
    is_clicked BOOLEAN NOT NULL,
    is_booked BOOLEAN NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_audit_log (
    id BIGSERIAL PRIMARY KEY,
    entity_type VARCHAR(50) NOT NULL,
    entity_id BIGINT NOT NULL,
    action VARCHAR(30) NOT NULL,
    old_values TEXT,
    new_values TEXT,
    performed_by BIGINT,
    ip_address VARCHAR(50),
    user_agent VARCHAR(500),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_bookings (
    id BIGSERIAL PRIMARY KEY,
    booking_number VARCHAR(30) NOT NULL,
    vendor_id BIGINT NOT NULL,
    resident_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL,
    booking_type VARCHAR(30) NOT NULL,
    scheduled_date DATE,
    scheduled_time TIME,
    address VARCHAR(500),
    special_instructions VARCHAR(1000),
    subtotal NUMERIC(12,2) NOT NULL,
    discount_amount NUMERIC(12,2),
    tax_amount NUMERIC(12,2),
    total_amount NUMERIC(12,2) NOT NULL,
    payment_status VARCHAR(30) NOT NULL,
    payment_method VARCHAR(30),
    cancelled_by BIGINT,
    cancellation_reason VARCHAR(500),
    completed_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vms_booking_items (
    id BIGSERIAL PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    service_id BIGINT,
    service_name VARCHAR(200) NOT NULL,
    quantity INTEGER NOT NULL,
    unit_price NUMERIC(12,2) NOT NULL,
    discount NUMERIC(12,2),
    tax NUMERIC(12,2),
    total NUMERIC(12,2) NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_booking_reschedules (
    id BIGSERIAL PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    original_date DATE NOT NULL,
    original_time TIME,
    new_date DATE NOT NULL,
    new_time TIME,
    reason VARCHAR(500),
    requested_by BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_booking_status_history (
    id BIGSERIAL PRIMARY KEY,
    booking_id BIGINT NOT NULL,
    from_status VARCHAR(30),
    to_status VARCHAR(30) NOT NULL,
    changed_by BIGINT,
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_contracts (
    id BIGSERIAL PRIMARY KEY,
    contract_number VARCHAR(30) NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    type VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    vendor_id BIGINT NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    value NUMERIC(14,2),
    payment_frequency VARCHAR(20),
    auto_renew BOOLEAN NOT NULL,
    renewal_notice_days INTEGER,
    penalty_clause VARCHAR(2000),
    termination_clause VARCHAR(2000),
    termination_reason VARCHAR(1000),
    signed_by_vendor BOOLEAN NOT NULL,
    signed_by_admin BOOLEAN NOT NULL,
    signed_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_contract_documents (
    id BIGSERIAL PRIMARY KEY,
    contract_id BIGINT NOT NULL,
    document_name VARCHAR(200) NOT NULL,
    file_url VARCHAR(500) NOT NULL,
    file_size BIGINT,
    document_type VARCHAR(50),
    uploaded_by BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_contract_escalation_matrix (
    id BIGSERIAL PRIMARY KEY,
    contract_id BIGINT NOT NULL,
    level INTEGER NOT NULL,
    contact_name VARCHAR(150) NOT NULL,
    contact_email VARCHAR(150),
    contact_phone VARCHAR(20),
    designation VARCHAR(100),
    escalation_time INTEGER,
    time_unit VARCHAR(20)
);

CREATE TABLE IF NOT EXISTS vms_contract_sla (
    id BIGSERIAL PRIMARY KEY,
    contract_id BIGINT NOT NULL,
    metric_name VARCHAR(150) NOT NULL,
    target_value VARCHAR(100) NOT NULL,
    unit VARCHAR(30),
    penalty_amount NUMERIC(12,2),
    measurement_freq VARCHAR(30),
    sort_order INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_contract_versions (
    id BIGSERIAL PRIMARY KEY,
    contract_id BIGINT NOT NULL,
    version INTEGER NOT NULL,
    change_summary VARCHAR(500),
    file_url VARCHAR(500),
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_goods_receipts (
    id BIGSERIAL PRIMARY KEY,
    grn_number VARCHAR(30) NOT NULL,
    po_id BIGINT NOT NULL,
    vendor_id BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL,
    received_date DATE NOT NULL,
    received_by BIGINT NOT NULL,
    notes VARCHAR(1000),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vms_goods_receipt_items (
    id BIGSERIAL PRIMARY KEY,
    grn_id BIGINT NOT NULL,
    po_item_id BIGINT,
    item_name VARCHAR(200) NOT NULL,
    ordered_quantity NUMERIC(10,2) NOT NULL,
    received_quantity NUMERIC(10,2) NOT NULL,
    accepted_quantity NUMERIC(10,2) NOT NULL,
    rejected_quantity NUMERIC(10,2),
    rejection_reason VARCHAR(500),
    sort_order INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_invoices (
    id BIGSERIAL PRIMARY KEY,
    invoice_number VARCHAR(30) NOT NULL,
    vendor_id BIGINT NOT NULL,
    booking_id BIGINT,
    work_order_id BIGINT,
    po_id BIGINT,
    contract_id BIGINT,
    status VARCHAR(30) NOT NULL,
    invoice_date DATE NOT NULL,
    due_date DATE,
    subtotal NUMERIC(14,2) NOT NULL,
    discount_amount NUMERIC(12,2),
    tax_amount NUMERIC(12,2),
    tds_amount NUMERIC(12,2),
    total_amount NUMERIC(14,2) NOT NULL,
    paid_amount NUMERIC(14,2),
    notes VARCHAR(1000),
    community_id BIGINT NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_invoice_items (
    id BIGSERIAL PRIMARY KEY,
    invoice_id BIGINT NOT NULL,
    description VARCHAR(500) NOT NULL,
    quantity NUMERIC(10,2) NOT NULL,
    unit VARCHAR(30),
    unit_price NUMERIC(12,2) NOT NULL,
    tax_percent NUMERIC(5,2),
    discount_percent NUMERIC(5,2),
    total NUMERIC(12,2) NOT NULL,
    sort_order INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_notification_logs (
    id BIGSERIAL PRIMARY KEY,
    template_id BIGINT,
    recipient_id BIGINT NOT NULL,
    channel VARCHAR(30) NOT NULL,
    subject VARCHAR(500) NOT NULL,
    body TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    sent_at TIMESTAMP,
    read_at TIMESTAMP,
    reference_type VARCHAR(50),
    reference_id BIGINT,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_notification_preferences (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    notification_type VARCHAR(50) NOT NULL,
    channel VARCHAR(30) NOT NULL,
    is_enabled BOOLEAN NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_notification_templates (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(100) NOT NULL,
    name VARCHAR(200) NOT NULL,
    channel VARCHAR(30) NOT NULL,
    subject VARCHAR(500) NOT NULL,
    body_template TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_payments (
    id BIGSERIAL PRIMARY KEY,
    payment_number VARCHAR(30) NOT NULL,
    vendor_id BIGINT NOT NULL,
    invoice_id BIGINT,
    booking_id BIGINT,
    type VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    amount NUMERIC(14,2) NOT NULL,
    payment_method VARCHAR(30),
    transaction_id VARCHAR(100),
    payment_date DATE,
    notes VARCHAR(500),
    gst_amount NUMERIC(12,2),
    tds_amount NUMERIC(12,2),
    commission_amount NUMERIC(12,2),
    net_amount NUMERIC(14,2) NOT NULL,
    community_id BIGINT NOT NULL,
    processed_by BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_purchase_orders (
    id BIGSERIAL PRIMARY KEY,
    po_number VARCHAR(30) NOT NULL,
    quotation_id BIGINT,
    vendor_id BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL,
    total_amount NUMERIC(12,2) NOT NULL,
    tax_amount NUMERIC(12,2),
    discount_amount NUMERIC(12,2),
    grand_total NUMERIC(12,2) NOT NULL,
    delivery_date DATE,
    delivery_address VARCHAR(500),
    payment_terms VARCHAR(500),
    terms_conditions VARCHAR(2000),
    approved_by BIGINT,
    approved_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vms_purchase_order_items (
    id BIGSERIAL PRIMARY KEY,
    po_id BIGINT NOT NULL,
    item_name VARCHAR(200) NOT NULL,
    specification VARCHAR(500),
    quantity NUMERIC(10,2) NOT NULL,
    unit VARCHAR(30),
    unit_price NUMERIC(12,2) NOT NULL,
    tax_percent NUMERIC(5,2),
    discount_percent NUMERIC(5,2),
    total NUMERIC(12,2) NOT NULL,
    received_quantity NUMERIC(10,2),
    sort_order INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_purchase_requests (
    id BIGSERIAL PRIMARY KEY,
    request_number VARCHAR(30) NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    status VARCHAR(30) NOT NULL,
    priority VARCHAR(20) NOT NULL,
    required_by_date DATE,
    department VARCHAR(100),
    total_estimated_cost NUMERIC(12,2),
    approved_by BIGINT,
    approved_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vms_purchase_request_items (
    id BIGSERIAL PRIMARY KEY,
    request_id BIGINT NOT NULL,
    item_name VARCHAR(200) NOT NULL,
    specification VARCHAR(500),
    quantity NUMERIC(10,2) NOT NULL,
    unit VARCHAR(30),
    estimated_price NUMERIC(12,2),
    sort_order INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_quotations (
    id BIGSERIAL PRIMARY KEY,
    quotation_number VARCHAR(30) NOT NULL,
    purchase_request_id BIGINT,
    vendor_id BIGINT NOT NULL,
    status VARCHAR(30) NOT NULL,
    total_amount NUMERIC(12,2) NOT NULL,
    tax_amount NUMERIC(12,2),
    discount_amount NUMERIC(12,2),
    grand_total NUMERIC(12,2) NOT NULL,
    delivery_days INTEGER,
    warranty_days INTEGER,
    payment_terms VARCHAR(500),
    validity_days INTEGER,
    notes VARCHAR(1000),
    community_id BIGINT NOT NULL,
    submitted_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_quotation_comparisons (
    id BIGSERIAL PRIMARY KEY,
    purchase_request_id BIGINT NOT NULL,
    title VARCHAR(200),
    status VARCHAR(30) NOT NULL,
    selected_quotation_id BIGINT,
    selected_by BIGINT,
    selected_at TIMESTAMP,
    ai_recommendation VARCHAR(2000),
    notes VARCHAR(1000),
    community_id BIGINT NOT NULL,
    created_by BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_quotation_items (
    id BIGSERIAL PRIMARY KEY,
    quotation_id BIGINT NOT NULL,
    item_name VARCHAR(200) NOT NULL,
    specification VARCHAR(500),
    quantity NUMERIC(10,2) NOT NULL,
    unit VARCHAR(30),
    unit_price NUMERIC(12,2) NOT NULL,
    tax_percent NUMERIC(5,2),
    discount_percent NUMERIC(5,2),
    total NUMERIC(12,2) NOT NULL,
    sort_order INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_ratings (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    booking_id BIGINT,
    overall_rating NUMERIC(3,2) NOT NULL,
    comment VARCHAR(2000),
    vendor_reply VARCHAR(2000),
    vendor_replied_at TIMESTAMP,
    reported BOOLEAN NOT NULL,
    report_reason VARCHAR(1000),
    is_anonymous BOOLEAN NOT NULL,
    status VARCHAR(20) NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_rating_criteria (
    id BIGSERIAL PRIMARY KEY,
    rating_id BIGINT NOT NULL,
    criteria_name VARCHAR(100) NOT NULL,
    score NUMERIC(3,2) NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_reviews (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    rating_id BIGINT,
    title VARCHAR(200) NOT NULL,
    content VARCHAR(5000) NOT NULL,
    pros VARCHAR(1000),
    cons VARCHAR(1000),
    is_verified_purchase BOOLEAN NOT NULL,
    helpful_count INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    vendor_reply VARCHAR(2000),
    vendor_reply_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_review_media (
    id BIGSERIAL PRIMARY KEY,
    review_id BIGINT NOT NULL,
    media_type VARCHAR(20) NOT NULL,
    media_url VARCHAR(500) NOT NULL,
    caption VARCHAR(200),
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_settlements (
    id BIGSERIAL PRIMARY KEY,
    settlement_number VARCHAR(30) NOT NULL,
    vendor_id BIGINT NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    total_earnings NUMERIC(14,2) NOT NULL,
    total_commission NUMERIC(14,2),
    total_tds NUMERIC(14,2),
    net_payable NUMERIC(14,2) NOT NULL,
    status VARCHAR(30) NOT NULL,
    paid_at TIMESTAMP,
    transaction_id VARCHAR(100),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vms_vendors (
    id BIGSERIAL PRIMARY KEY,
    business_name VARCHAR(200) NOT NULL,
    slug VARCHAR(200),
    business_type VARCHAR(40) NOT NULL,
    status VARCHAR(30) NOT NULL,
    description VARCHAR(2000),
    logo_url VARCHAR(500),
    cover_image_url VARCHAR(500),
    gst_number VARCHAR(30),
    pan VARCHAR(20),
    trade_license VARCHAR(100),
    insurance_number VARCHAR(100),
    website VARCHAR(300),
    years_of_experience INTEGER,
    number_of_employees INTEGER,
    emergency_contact VARCHAR(20),
    emergency_name VARCHAR(120),
    average_rating NUMERIC(3,2),
    total_ratings INTEGER,
    total_jobs_completed INTEGER,
    commission_rate NUMERIC(5,2),
    verified BOOLEAN NOT NULL,
    featured BOOLEAN NOT NULL,
    vacation_mode BOOLEAN NOT NULL,
    emergency_available BOOLEAN NOT NULL,
    max_daily_jobs INTEGER,
    user_id BIGINT,
    community_id BIGINT NOT NULL,
    category_id BIGINT,
    approved_by BIGINT,
    approved_at TIMESTAMP,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vms_vendor_approval_steps (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    step_name VARCHAR(100) NOT NULL,
    step_order INTEGER NOT NULL,
    status VARCHAR(30) NOT NULL,
    assigned_to BIGINT,
    completed_by BIGINT,
    completed_at TIMESTAMP,
    comments VARCHAR(1000),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_branches (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    name VARCHAR(150) NOT NULL,
    address VARCHAR(500),
    city VARCHAR(100),
    state VARCHAR(100),
    pincode VARCHAR(10),
    latitude NUMERIC(10,7),
    longitude NUMERIC(10,7),
    phone VARCHAR(20),
    email VARCHAR(150),
    is_head_office BOOLEAN NOT NULL,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_breaks (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    day_of_week INTEGER NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_categories (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    slug VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    icon VARCHAR(100),
    parent_id BIGINT,
    sort_order INTEGER NOT NULL,
    active BOOLEAN NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_documents (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    document_type VARCHAR(50) NOT NULL,
    document_name VARCHAR(200) NOT NULL,
    file_url VARCHAR(500) NOT NULL,
    file_size BIGINT,
    mime_type VARCHAR(100),
    reference_number VARCHAR(100),
    status VARCHAR(30) NOT NULL,
    issue_date DATE,
    expiry_date DATE,
    renewal_date DATE,
    approved_by BIGINT,
    approved_at TIMESTAMP,
    version INTEGER NOT NULL,
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_document_versions (
    id BIGSERIAL PRIMARY KEY,
    document_id BIGINT NOT NULL,
    version INTEGER NOT NULL,
    file_url VARCHAR(500) NOT NULL,
    file_size BIGINT,
    uploaded_by BIGINT,
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_favorites (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_gallery (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    url VARCHAR(500) NOT NULL,
    media_type VARCHAR(20) NOT NULL,
    caption VARCHAR(300),
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_holidays (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    holiday_date DATE NOT NULL,
    name VARCHAR(150),
    recurring BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_invitations (
    id BIGSERIAL PRIMARY KEY,
    email VARCHAR(150) NOT NULL,
    phone VARCHAR(20),
    invitation_code VARCHAR(50) NOT NULL,
    status VARCHAR(30) NOT NULL,
    category_id BIGINT,
    invited_by BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    expires_at TIMESTAMP NOT NULL,
    accepted_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_languages (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    language VARCHAR(50) NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_leaves (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    reason VARCHAR(500),
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_owners (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    name VARCHAR(150) NOT NULL,
    designation VARCHAR(100),
    email VARCHAR(150),
    phone VARCHAR(20),
    aadhaar VARCHAR(20),
    pan VARCHAR(20),
    photo_url VARCHAR(500),
    is_primary BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_performance (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    avg_rating NUMERIC(3,2),
    total_ratings INTEGER NOT NULL,
    total_bookings INTEGER NOT NULL,
    completed_bookings INTEGER NOT NULL,
    cancelled_bookings INTEGER NOT NULL,
    on_time_completion_rate NUMERIC(5,2),
    response_time_minutes INTEGER,
    total_revenue NUMERIC(14,2),
    performance_score NUMERIC(5,2),
    performance_tier VARCHAR(20),
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_performance_snapshots (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    snapshot_date DATE NOT NULL,
    period_type VARCHAR(20) NOT NULL,
    bookings_count INTEGER NOT NULL,
    revenue NUMERIC(14,2),
    avg_rating NUMERIC(3,2),
    completion_rate NUMERIC(5,2),
    on_time_rate NUMERIC(5,2),
    new_customers INTEGER NOT NULL,
    repeat_customers INTEGER NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_registrations (
    id BIGSERIAL PRIMARY KEY,
    business_name VARCHAR(200) NOT NULL,
    contact_name VARCHAR(150) NOT NULL,
    email VARCHAR(150) NOT NULL,
    phone VARCHAR(20) NOT NULL,
    business_type VARCHAR(40),
    description VARCHAR(2000),
    address VARCHAR(500),
    city VARCHAR(100),
    state VARCHAR(100),
    pincode VARCHAR(10),
    gst_number VARCHAR(30),
    pan_number VARCHAR(20),
    applicant_user_id BIGINT,
    reviewed_by BIGINT,
    reviewed_at TIMESTAMP,
    rejection_reason VARCHAR(1000),
    category_id BIGINT,
    source VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    notes VARCHAR(1000),
    invited_by BIGINT,
    community_id BIGINT NOT NULL,
    vendor_id BIGINT,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_services (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    category_id BIGINT,
    name VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    base_price NUMERIC(12,2) NOT NULL,
    price_unit VARCHAR(30),
    discount_percent NUMERIC(5,2),
    membership_price NUMERIC(12,2),
    emergency_price NUMERIC(12,2),
    gst_percent NUMERIC(5,2),
    duration_minutes INTEGER,
    warranty_days INTEGER,
    cancellation_policy VARCHAR(1000),
    required_equipment VARCHAR(500),
    required_staff INTEGER,
    status VARCHAR(20) NOT NULL,
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_service_areas (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    area_name VARCHAR(150) NOT NULL,
    city VARCHAR(100),
    pincode VARCHAR(10),
    radius_km NUMERIC(6,2),
    latitude NUMERIC(10,7),
    longitude NUMERIC(10,7),
    active BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_service_images (
    id BIGSERIAL PRIMARY KEY,
    service_id BIGINT NOT NULL,
    url VARCHAR(500) NOT NULL,
    media_type VARCHAR(20) NOT NULL,
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_service_pricing_tiers (
    id BIGSERIAL PRIMARY KEY,
    service_id BIGINT NOT NULL,
    tier_name VARCHAR(100) NOT NULL,
    description VARCHAR(500),
    price NUMERIC(12,2) NOT NULL,
    unit VARCHAR(30),
    min_quantity INTEGER,
    max_quantity INTEGER,
    sort_order INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_social_media (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    platform VARCHAR(50) NOT NULL,
    url VARCHAR(500) NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_verifications (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    type VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    reference_number VARCHAR(100),
    verified_value VARCHAR(200),
    verified_at TIMESTAMP,
    verified_by BIGINT,
    expiry_date DATE,
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_wallet (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    balance NUMERIC(14,2) NOT NULL,
    total_earned NUMERIC(14,2) NOT NULL,
    total_withdrawn NUMERIC(14,2) NOT NULL,
    total_commission NUMERIC(14,2) NOT NULL,
    last_payout_at TIMESTAMP,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_vendor_working_hours (
    id BIGSERIAL PRIMARY KEY,
    vendor_id BIGINT NOT NULL,
    day_of_week INTEGER NOT NULL,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    is_working_day BOOLEAN NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_wallet_transactions (
    id BIGSERIAL PRIMARY KEY,
    wallet_id BIGINT NOT NULL,
    type VARCHAR(20) NOT NULL,
    amount NUMERIC(14,2) NOT NULL,
    balance_after NUMERIC(14,2) NOT NULL,
    reference_type VARCHAR(30),
    reference_id BIGINT,
    description VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_work_orders (
    id BIGSERIAL PRIMARY KEY,
    work_order_number VARCHAR(30) NOT NULL,
    title VARCHAR(200) NOT NULL,
    description VARCHAR(2000),
    type VARCHAR(30) NOT NULL,
    priority VARCHAR(20) NOT NULL,
    status VARCHAR(30) NOT NULL,
    vendor_id BIGINT,
    assigned_to BIGINT,
    booking_id BIGINT,
    ticket_id BIGINT,
    community_id BIGINT NOT NULL,
    location VARCHAR(300),
    scheduled_date DATE,
    scheduled_time TIME,
    started_at TIMESTAMP,
    completed_at TIMESTAMP,
    estimated_cost NUMERIC(12,2),
    actual_cost NUMERIC(12,2),
    resident_approved BOOLEAN,
    resident_approved_at TIMESTAMP,
    created_by BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS vms_work_order_items (
    id BIGSERIAL PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    description VARCHAR(500) NOT NULL,
    quantity INTEGER NOT NULL,
    unit_price NUMERIC(12,2),
    status VARCHAR(20) NOT NULL,
    completed_at TIMESTAMP,
    sort_order INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_work_order_materials (
    id BIGSERIAL PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    material_name VARCHAR(200) NOT NULL,
    quantity NUMERIC(10,2) NOT NULL,
    unit VARCHAR(30),
    unit_cost NUMERIC(12,2),
    total_cost NUMERIC(12,2),
    provided_by VARCHAR(30)
);

CREATE TABLE IF NOT EXISTS vms_work_order_photos (
    id BIGSERIAL PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    url VARCHAR(500) NOT NULL,
    photo_type VARCHAR(20) NOT NULL,
    caption VARCHAR(300),
    uploaded_by BIGINT,
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_work_order_signatures (
    id BIGSERIAL PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    signer_type VARCHAR(20) NOT NULL,
    signer_name VARCHAR(150) NOT NULL,
    signature_url VARCHAR(500) NOT NULL,
    signed_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS vms_work_order_status_history (
    id BIGSERIAL PRIMARY KEY,
    work_order_id BIGINT NOT NULL,
    from_status VARCHAR(30),
    to_status VARCHAR(30) NOT NULL,
    changed_by BIGINT,
    notes VARCHAR(500),
    created_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS visitor_audit_log (
    id BIGSERIAL PRIMARY KEY,
    visitor_pass_id BIGINT,
    visitor_name VARCHAR(100),
    action VARCHAR(50) NOT NULL,
    performed_by VARCHAR(100),
    details VARCHAR(500),
    timestamp TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS visitor_pass (
    id BIGSERIAL PRIMARY KEY,
    version BIGINT NOT NULL,
    pass_code VARCHAR(12) NOT NULL,
    idempotency_key VARCHAR(100),
    visitor_name VARCHAR(100) NOT NULL,
    visitor_phone VARCHAR(15),
    vehicle_number VARCHAR(20),
    purpose VARCHAR(500),
    pass_type VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    expected_at TIMESTAMP,
    checked_in_at TIMESTAMP,
    checked_out_at TIMESTAMP,
    flat_number VARCHAR(30),
    otp_hash VARCHAR(64),
    otp_attempts INTEGER NOT NULL,
    otp_expires_at TIMESTAMP,
    gate_in VARCHAR(100),
    gate_out VARCHAR(100),
    guard_in VARCHAR(100),
    guard_out VARCHAR(100),
    visitor_photo TEXT,
    photo_captured_at TIMESTAMP,
    encrypted_token VARCHAR(500),
    resident_id BIGINT NOT NULL,
    community_id BIGINT NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS manacommunity.accountability_alert (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    partner_user_id BIGINT,
    alert_type VARCHAR(30) NOT NULL,
    triggered_at TIMESTAMP NOT NULL,
    message VARCHAR(500),
    data_json jsonb,
    is_read BOOLEAN NOT NULL,
    created_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.accountability_partner (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    partner_user_id BIGINT NOT NULL,
    consent_status VARCHAR(50),
    consent_type VARCHAR(50),
    started_date DATE,
    active BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.challenge_participant (
    id BIGSERIAL PRIMARY KEY,
    challenge_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    current_progress INTEGER,
    joined_date DATE,
    completed BOOLEAN,
    completed_date DATE,
    badge_earned BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.food_catalog (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    name_local VARCHAR(255),
    category VARCHAR(255),
    cuisine VARCHAR(255),
    serving_size VARCHAR(255),
    serving_unit VARCHAR(255),
    calories_per_serving INTEGER,
    protein_per_serving NUMERIC(19,4),
    carbs_per_serving NUMERIC(19,4),
    fat_per_serving NUMERIC(19,4),
    fiber_per_serving NUMERIC(19,4),
    is_vegetarian BOOLEAN,
    is_vegan BOOLEAN,
    region VARCHAR(255),
    verified BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.meal_item (
    id BIGSERIAL PRIMARY KEY,
    meal_log_id BIGINT NOT NULL,
    food_name VARCHAR(255) NOT NULL,
    food_name_local VARCHAR(255),
    quantity NUMERIC(19,4),
    unit VARCHAR(255),
    calories INTEGER,
    protein NUMERIC(19,4),
    carbs NUMERIC(19,4),
    fat NUMERIC(19,4),
    fiber NUMERIC(19,4),
    food_catalog_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.meal_log (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    meal_type VARCHAR(50) NOT NULL,
    meal_date DATE NOT NULL,
    meal_time TIME,
    source_type VARCHAR(50),
    original_input VARCHAR(1000),
    photo_url VARCHAR(255),
    total_calories INTEGER,
    total_protein NUMERIC(19,4),
    total_carbs NUMERIC(19,4),
    total_fat NUMERIC(19,4),
    total_fiber NUMERIC(19,4),
    ai_confidence NUMERIC(19,4),
    junk_food_score NUMERIC(19,4),
    is_junk_food BOOLEAN,
    status VARCHAR(50),
    notes VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.sports_workout_link (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    booking_id BIGINT,
    workout_log_id BIGINT,
    sport_type VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS manacommunity.step_log (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    log_date DATE NOT NULL,
    step_count INTEGER NOT NULL,
    distance_km NUMERIC(8,3),
    active_minutes INTEGER,
    source VARCHAR(20) NOT NULL,
    device_id BIGINT,
    created_at TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS manacommunity.trainer_program (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(255) NOT NULL,
    description TEXT,
    difficulty VARCHAR(255) NOT NULL,
    target_goal VARCHAR(255),
    duration_weeks INTEGER NOT NULL,
    is_public BOOLEAN NOT NULL,
    created_by_user_id BIGINT,
    thumbnail_url VARCHAR(255),
    created_at TIMESTAMP WITH TIME ZONE,
    updated_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS manacommunity.trainer_program_day (
    id BIGSERIAL PRIMARY KEY,
    program_id BIGINT NOT NULL,
    week_number INTEGER NOT NULL,
    day_number INTEGER NOT NULL,
    day_name VARCHAR(255),
    is_rest_day BOOLEAN NOT NULL,
    focus VARCHAR(255),
    exercises TEXT,
    total_duration_min INTEGER,
    notes TEXT
);

CREATE TABLE IF NOT EXISTS manacommunity.user_program_enrollment (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    program_id BIGINT NOT NULL,
    start_date DATE NOT NULL,
    current_week INTEGER NOT NULL,
    current_day INTEGER NOT NULL,
    status VARCHAR(255) NOT NULL,
    enrolled_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE IF NOT EXISTS manacommunity.water_log (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    log_date DATE NOT NULL,
    log_time TIME,
    amount_ml INTEGER NOT NULL,
    notes VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.wellness_challenge (
    id BIGSERIAL PRIMARY KEY,
    title VARCHAR(255) NOT NULL,
    description VARCHAR(2000),
    challenge_type VARCHAR(50) NOT NULL,
    status VARCHAR(50) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    target_value INTEGER,
    target_unit VARCHAR(255),
    max_participants INTEGER,
    community_id BIGINT,
    created_by_user_id BIGINT,
    badge_name VARCHAR(255),
    badge_icon VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.wellness_profile (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    height_cm NUMERIC(19,4),
    weight_kg NUMERIC(19,4),
    target_weight_kg NUMERIC(19,4),
    age INTEGER,
    gender VARCHAR(255),
    activity_level VARCHAR(50),
    goal_type VARCHAR(50),
    coaching_style VARCHAR(50),
    daily_calorie_target INTEGER,
    daily_protein_target INTEGER,
    daily_carbs_target INTEGER,
    daily_fat_target INTEGER,
    daily_water_target_ml INTEGER,
    sharing_preference VARCHAR(50),
    dietary_restrictions VARCHAR(255),
    allergies VARCHAR(255),
    health_conditions VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS manacommunity.wellness_provider (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    provider_type VARCHAR(50) NOT NULL,
    specialty VARCHAR(255),
    description VARCHAR(2000),
    experience_years INTEGER,
    rating NUMERIC(19,4),
    total_reviews INTEGER,
    consultation_fee NUMERIC(19,4),
    available_online BOOLEAN,
    available_in_person BOOLEAN,
    location VARCHAR(255),
    phone VARCHAR(255),
    email VARCHAR(255),
    photo_url VARCHAR(255),
    community_id BIGINT,
    verified BOOLEAN,
    active BOOLEAN,
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS bot_session_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    conversation_flow VARCHAR(255),
    session_timeout_minutes INTEGER,
    actual_gap_minutes INTEGER,
    session_expired BOOLEAN,
    state_recovered BOOLEAN,
    user_input VARCHAR(255),
    invalid_input_handled BOOLEAN,
    bot_response VARCHAR(255),
    pdf_receipt_generated BOOLEAN,
    payment_method VARCHAR(255),
    upi_callback_received BOOLEAN,
    receipt_generation_delay_ms INTEGER,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS dlt_template_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    channel VARCHAR(50),
    template_name VARCHAR(255),
    dlt_entity_id VARCHAR(255),
    dlt_template_id VARCHAR(255),
    dlt_registered BOOLEAN,
    language VARCHAR(255),
    variable_count INTEGER,
    max_variable_chars INTEGER,
    actual_variable_chars INTEGER,
    char_limit_exceeded BOOLEAN,
    delivery_successful BOOLEAN,
    delivery_rate_percent DOUBLE PRECISION,
    delivery_failure_reason VARCHAR(255),
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

CREATE TABLE IF NOT EXISTS interactive_button_tests (
    id BIGSERIAL PRIMARY KEY,
    community_id VARCHAR(255),
    test_case_code VARCHAR(255),
    test_case_name VARCHAR(255),
    scenario VARCHAR(50),
    visitor_name VARCHAR(255),
    whatsapp_action VARCHAR(255),
    mobile_app_action VARCHAR(255),
    action_delay_ms INTEGER,
    concurrent_actions BOOLEAN,
    single_winner_locked BOOLEAN,
    winning_action VARCHAR(255),
    losing_action VARCHAR(255),
    duplicate_webhook_received BOOLEAN,
    webhook_count INTEGER,
    webhook_deduped BOOLEAN,
    test_result VARCHAR(50),
    failure_reason VARCHAR(255),
    created_at TIMESTAMP,
    updated_at TIMESTAMP,
    created_by BIGINT,
    updated_by BIGINT
);

