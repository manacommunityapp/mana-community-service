package com.manacommunity.api.constants;

import com.manacommunity.api.constants.permissions.*;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ModuleConstants {

    private ModuleConstants() {}

    public static final String CATALOG_VERSION = "v2";

    public record ModuleDef(String key, String label, int sortOrder) {}

    public record SubmoduleDef(String key, String label) {}

    public record ModuleCatalogDef(
            String key,
            String label,
            String category,
            int sortOrder,
            String parentModuleKey,
            List<String> inheritEnabledFrom,
            List<String> aliases,
            List<SubmoduleDef> submodules
    ) {}

    // ── Community & Governance ──────────────────────────────────────────────
    public static final String MODULE_COMMUNITY_FEED     = "COMMUNITY_FEED";
    public static final String MODULE_COMMUNITY_PINS     = "COMMUNITY_PINS";
    public static final String MODULE_NOTICES            = "NOTICES";
    public static final String MODULE_POLLS              = "POLLS";
    public static final String MODULE_GOVERNANCE         = "GOVERNANCE";

    // ── Security, Gate & Safety ─────────────────────────────────────────────
    public static final String MODULE_VISITORS           = "VISITORS";
    public static final String MODULE_GUARDS             = "GUARDS";
    public static final String MODULE_PARKING            = "PARKING";
    public static final String MODULE_SAFETY             = "SAFETY";
    public static final String MODULE_EMERGENCY          = "EMERGENCY";

    // ── Facilities, Ops & Hardware ──────────────────────────────────────────
    public static final String MODULE_BOOKINGS           = "BOOKINGS";
    public static final String MODULE_CLUBHOUSE_POS      = "CLUBHOUSE_POS";
    public static final String MODULE_HELPDESK           = "HELPDESK";
    public static final String MODULE_MAINTENANCE        = "MAINTENANCE";
    public static final String MODULE_IOT_MGMT           = "IOT_MGMT";
    public static final String MODULE_COMMUNITY_MGMT     = "COMMUNITY_MGMT";
    public static final String MODULE_BUILDER_HANDOVER   = "BUILDER_HANDOVER";

    // ── Finance, Payments & Wealth ──────────────────────────────────────────
    public static final String MODULE_FINANCE_MGMT       = "FINANCE_MGMT";
    public static final String MODULE_PAYMENTS           = "PAYMENTS";
    public static final String MODULE_PERSONAL_FINANCE   = "PERSONAL_FINANCE";
    public static final String MODULE_INSURANCE          = "INSURANCE";

    // ── Lifestyle, Sports & Engagement ──────────────────────────────────────
    public static final String MODULE_SPORTS             = "SPORTS";
    public static final String MODULE_EVENTS             = "EVENTS";
    public static final String MODULE_SOCIAL_CIRCLES     = "SOCIAL_CIRCLES";
    public static final String MODULE_ENTERTAINMENT      = "ENTERTAINMENT";
    public static final String MODULE_DISCOVER           = "DISCOVER";
    public static final String MODULE_JOBS               = "JOBS";
    public static final String MODULE_TRIPS              = "TRIPS";
    public static final String MODULE_MANAKIT_TOOLS      = "MANAKIT_TOOLS";

    // ── Commerce, Food & Services ───────────────────────────────────────────
    public static final String MODULE_MARKETPLACE        = "MARKETPLACE";
    public static final String MODULE_COMMERCE           = "COMMERCE";
    public static final String MODULE_JEWELLERY          = "JEWELLERY";
    public static final String MODULE_GROUP_BUYING       = "GROUP_BUYING";
    public static final String MODULE_COMMUNITY_OFFERS   = "COMMUNITY_OFFERS";
    public static final String MODULE_FOOD_OS            = "FOOD_OS";
    public static final String MODULE_VENDOR_MANAGEMENT  = "VENDOR_MANAGEMENT";
    public static final String MODULE_SERVICE_PLATFORM   = "SERVICE_PLATFORM";
    public static final String MODULE_HOME_SERVICES      = "HOME_SERVICES";

    // ── Education, Health & Enterprise Admin ────────────────────────────────
    public static final String MODULE_ACADEMY            = "ACADEMY";
    public static final String MODULE_EDUCATION          = "EDUCATION";
    public static final String MODULE_HEALTH             = "HEALTH";
    public static final String MODULE_CPOS               = "CPOS";
    public static final String MODULE_HRM                = "HRM";
    public static final String MODULE_ADMIN_HUB          = "ADMIN_HUB";

    private static SubmoduleDef sub(String key, String label) {
        return new SubmoduleDef(key, label);
    }

    public static final List<ModuleCatalogDef> MODULE_CATALOG = List.of(
        new ModuleCatalogDef(
            MODULE_COMMUNITY_FEED, "Community Feed", "COMMUNITY", 1, null,
            List.of(), List.of("COMMUNITY_HIGHLIGHT", "AI_CHAT"),
            List.of(
                sub("FEED_POSTS", "Community Posts & Reactions"),
                sub("ANNOUNCEMENTS", "Community Announcements"),
                sub("FORUM", "Resident Forum & Discussions"),
                sub("DIRECTORY", "Resident & Who-to-Call Directory")
            )
        ),
        new ModuleCatalogDef(
            MODULE_COMMUNITY_PINS, "Community Pins", "COMMUNITY", 2, MODULE_COMMUNITY_FEED,
            List.of(), List.of(),
            List.of(
                sub("PINNED_UPDATES", "Pinned Resident & Admin Updates")
            )
        ),
        new ModuleCatalogDef(
            MODULE_NOTICES, "Notices", "COMMUNITY", 3, null,
            List.of(), List.of(),
            List.of(
                sub("NOTICE_BOARD", "Notices & Circulars"),
                sub("STATUTORY_NOTICES", "Statutory Notices")
            )
        ),
        new ModuleCatalogDef(
            MODULE_POLLS, "Polls", "COMMUNITY", 4, null,
            List.of(), List.of(),
            List.of(
                sub("COMMUNITY_POLLS", "Quick Polls & Voting"),
                sub("SURVEYS", "Resident Surveys")
            )
        ),
        new ModuleCatalogDef(
            MODULE_GOVERNANCE, "Governance & AGM", "GOVERNANCE", 5, MODULE_COMMUNITY_MGMT,
            List.of(), List.of(),
            List.of(
                sub("MEETINGS", "AGM & Committee Meetings"),
                sub("PROPOSALS", "Resident Proposals"),
                sub("SECRET_BALLOT", "Secret Ballot Voting & Eligibility"),
                sub("RESOLUTIONS", "Resolutions Board"),
                sub("DIGITAL_VAULT", "Governance Digital Vault"),
                sub("COMMITTEE_ELECTIONS", "Committee & Elections"),
                sub("NOC_REQUESTS", "Society NOC Workflows"),
                sub("BYLAWS", "Community Bylaws & Rules")
            )
        ),
        new ModuleCatalogDef(
            MODULE_VISITORS, "Visitors", "SECURITY_ACCESS", 6, null,
            List.of(), List.of(),
            List.of(
                sub("GUEST_PASSES", "Guest Invites, Group Invites & Whitelist"),
                sub("PARCEL_ROOM", "Parcel & Delivery Room"),
                sub("ACCESS_CONTROL", "Access Cards, Biometric Turnstiles & Face Kiosk"),
                sub("INTERCOM_MATRIX", "Intercom Routing & Matrix"),
                sub("MOVE_REQUESTS", "Move-In / Move-Out Gate Passes")
            )
        ),
        new ModuleCatalogDef(
            MODULE_GUARDS, "Guards & Patrol Ops", "SECURITY_ACCESS", 7, MODULE_VISITORS,
            List.of(MODULE_VISITORS), List.of(),
            List.of(
                sub("GUARD_ROSTER", "Guard Roster & Shift Handover"),
                sub("PATROL_OPS", "Patrol Checkpoints & Tag Scans"),
                sub("GATE_SECURITY", "Gate Register, Goods Passes & Watchlist"),
                sub("CHILD_SECURITY", "Child Exit Verification & Security")
            )
        ),
        new ModuleCatalogDef(
            MODULE_PARKING, "Parking, ANPR & EV", "SECURITY_ACCESS", 8, MODULE_VISITORS,
            List.of(MODULE_VISITORS), List.of("PARKING_MGMT"),
            List.of(
                sub("PARKING_SLOTS", "Resident & Visitor Parking Allocation"),
                sub("ANPR_GATES", "ANPR Live Camera & Gate Monitor"),
                sub("EV_CHARGING", "EV Charger Slots & Billing")
            )
        ),
        new ModuleCatalogDef(
            MODULE_SAFETY, "Safety & Command Center", "SECURITY_ACCESS", 9, MODULE_VISITORS,
            List.of(MODULE_VISITORS), List.of(),
            List.of(
                sub("SAFETY_COMMAND", "Safety Command Center"),
                sub("TRUST_SAFETY", "Community Trust, Safety & Moderation")
            )
        ),
        new ModuleCatalogDef(
            MODULE_EMERGENCY, "Emergency & SOS", "SECURITY_ACCESS", 10, null,
            List.of(), List.of(),
            List.of(
                sub("SOS_ALERTS", "One-Tap SOS & Panic Alerts"),
                sub("EMERGENCY_CONTACTS", "Emergency Contacts & Escalation"),
                sub("RESPONDER_DISPATCH", "Incident Tracker & Responder Dispatch")
            )
        ),
        new ModuleCatalogDef(
            MODULE_BOOKINGS, "Bookings", "FACILITIES_OPS", 11, null,
            List.of(), List.of("AMENITY_MGMT", "FACILITIES"),
            List.of(
                sub("AMENITY_BOOKING", "Amenity & Facility Slot Booking"),
                sub("BOOKING_RULES", "Per-Flat Quotas, Cooldowns & Terms"),
                sub("RESOURCE_ADMIN", "Resource & Venue Administration")
            )
        ),
        new ModuleCatalogDef(
            MODULE_CLUBHOUSE_POS, "Clubhouse POS", "FACILITIES_OPS", 12, MODULE_BOOKINGS,
            List.of(), List.of(),
            List.of(
                sub("GUEST_BILLING", "Clubhouse Guest Billing & Passes"),
                sub("CLUBHOUSE_TERMINAL", "Clubhouse F&B & Facility POS")
            )
        ),
        new ModuleCatalogDef(
            MODULE_HELPDESK, "Helpdesk", "FACILITIES_OPS", 13, null,
            List.of(), List.of("HELPDESK_MGMT"),
            List.of(
                sub("TICKETS", "Resident Complaints & Requests"),
                sub("SLA_ESCALATION", "SLA Tracking & Technician Dispatch"),
                sub("CLOSURE_VERIFICATION", "OTP Closure & Feedback")
            )
        ),
        new ModuleCatalogDef(
            MODULE_MAINTENANCE, "Maintenance", "FACILITIES_OPS", 14, MODULE_COMMUNITY_MGMT,
            List.of(MODULE_COMMUNITY_MGMT), List.of(),
            List.of(
                sub("PREVENTIVE_SCHEDULES", "Preventive Maintenance Schedules"),
                sub("UTILITY_INFRA", "Generator, Water & STP Operations"),
                sub("AMC_CONTRACTS", "Appliance & AMC Contracts")
            )
        ),
        new ModuleCatalogDef(
            MODULE_IOT_MGMT, "IoT & Smart Metering", "FACILITIES_OPS", 15, MODULE_COMMUNITY_MGMT,
            List.of(), List.of("AUTOMATION"),
            List.of(
                sub("SMART_METERS", "Prepaid & Postpaid Utility Meters"),
                sub("IOT_SENSORS", "IoT Telemetry & Edge Gateways"),
                sub("SMART_DEVICES", "Community Smart Devices Registry")
            )
        ),
        new ModuleCatalogDef(
            MODULE_COMMUNITY_MGMT, "Community Mgmt", "FACILITIES_OPS", 16, null,
            List.of(), List.of("PROCUREMENT", "PROJECTS", "INTELLIGENCE"),
            List.of(
                sub("INVENTORY_WAREHOUSE", "Inventory, Lots, Picking & Warehouses"),
                sub("PROCUREMENT_RFQ", "Purchase Requisitions, RFQ & Auctions"),
                sub("ASSET_AUDIT", "Society Asset Registry & Audits"),
                sub("FM_CONTROL_ROOM", "Facility Manager Control Room & Insights")
            )
        ),
        new ModuleCatalogDef(
            MODULE_BUILDER_HANDOVER, "Builder Handover", "FACILITIES_OPS", 17, MODULE_COMMUNITY_MGMT,
            List.of(), List.of(),
            List.of(
                sub("SNAGGING_INSPECTION", "Common Area & Unit Snagging"),
                sub("DEFECT_LIABILITY", "Defect Liability & RWA Handover Checklists")
            )
        ),
        new ModuleCatalogDef(
            MODULE_FINANCE_MGMT, "Finance Mgmt", "FINANCE_PAYMENTS", 18, null,
            List.of(), List.of("SOCIETY_FINANCE"),
            List.of(
                sub("MAINTENANCE_BILLING", "Maintenance Dues, Targeted Billing & Late Fees"),
                sub("GENERAL_LEDGER", "Chart of Accounts, Vouchers & BRS"),
                sub("EXPENSES_BUDGETS", "Expenses, Petty Cash & Event/Tournament Budgets"),
                sub("STATUTORY_TAX", "GST, TDS, Compliance & Tally Sync"),
                sub("DEFAULTER_CONTROLS", "Advances, Deposits & Restriction Policies")
            )
        ),
        new ModuleCatalogDef(
            MODULE_PAYMENTS, "Mana Pay & BBPS", "FINANCE_PAYMENTS", 19, MODULE_FINANCE_MGMT,
            List.of(MODULE_FINANCE_MGMT), List.of("MANA_PAY"),
            List.of(
                sub("UNIFIED_CHECKOUT", "ManaPay, Razorpay & Cashfree Gateways"),
                sub("BBPS_RECHARGE", "BBPS Utility Bill Pay & Mobile Recharge"),
                sub("AUTOPAY_MANDATES", "Recurring Autopay Mandates & Receipts"),
                sub("COMMUNITY_WALLET", "Community Wallet & Rewards Vouchers")
            )
        ),
        new ModuleCatalogDef(
            MODULE_PERSONAL_FINANCE, "Personal Finance & Wealth", "FINANCE_PAYMENTS", 20, MODULE_FINANCE_MGMT,
            List.of(MODULE_FINANCE_MGMT), List.of(),
            List.of(
                sub("PFM_DASHBOARD", "My Money & Personal Expense Tracking"),
                sub("KHATABOOK", "KhataBook & Ledger"),
                sub("MANA_SPLIT", "Group Expense & Bill Splitting"),
                sub("WEALTH_PRODUCTS", "Fixed Deposits, Digital Gold, Mutual Funds & Loans")
            )
        ),
        new ModuleCatalogDef(
            MODULE_INSURANCE, "Insurance Hub", "FINANCE_PAYMENTS", 21, null,
            List.of(), List.of(),
            List.of(
                sub("INSURANCE_CATALOG", "Policy Discovery & Comparison"),
                sub("CLAIMS_POLICIES", "My Policies & Claims Tracking")
            )
        ),
        new ModuleCatalogDef(
            MODULE_SPORTS, "Sports", "LIFESTYLE_ENGAGEMENT", 22, null,
            List.of(), List.of(),
            List.of(
                sub("TOURNAMENTS_REG", "Tournaments, External & Multi-Sport Registration"),
                sub("TEAMS_PLAYERS", "Teams, Player Pool & Matchmaking"),
                sub("PLAYER_AUCTIONS", "Live Auctions & Bidding Rooms"),
                sub("LIVE_SCORING", "Match Schedules, Live Scoring & Streaming"),
                sub("LEADERBOARDS", "Standings, Rankings & Challenges"),
                sub("SPORTS_VENUES", "Venue Booking, Coaching & Vendor Portal")
            )
        ),
        new ModuleCatalogDef(
            MODULE_EVENTS, "Events", "LIFESTYLE_ENGAGEMENT", 23, null,
            List.of(), List.of("CALENDAR"),
            List.of(
                sub("EVENT_REGISTRATIONS", "Event Schedule, Custom Forms & Ticketing"),
                sub("CULTURAL_POOJA", "Cultural Events, Pooja Seva & Meal Tokens"),
                sub("EVENT_OPS", "Volunteers, Departments, Gate Passes & Gallery"),
                sub("FUNDRAISING_SPONSORS", "Fundraising, Donations, Auctions & Sponsors")
            )
        ),
        new ModuleCatalogDef(
            MODULE_SOCIAL_CIRCLES, "Social Circles & Kitty Party", "LIFESTYLE_ENGAGEMENT", 24, MODULE_EVENTS,
            List.of(), List.of("KITTY_PARTY", "SOCIAL"),
            List.of(
                sub("KITTY_CIRCLES", "Kitty Party Circles, Ledger & Payout Rotation"),
                sub("HOUSIE_GAMES", "Live Housie Rooms & Expense Split"),
                sub("INTEREST_CIRCLES", "Hobby & Social Circles")
            )
        ),
        new ModuleCatalogDef(
            MODULE_ENTERTAINMENT, "Entertainment & Movies", "LIFESTYLE_ENGAGEMENT", 25, null,
            List.of(), List.of("MOVIES"),
            List.of(
                sub("MOVIE_NIGHTS", "Community Movie Nights & Seat Reservations"),
                sub("EXPERIENCES", "Local Experiences & Shows")
            )
        ),
        new ModuleCatalogDef(
            MODULE_DISCOVER, "Discover", "LIFESTYLE_ENGAGEMENT", 26, null,
            List.of(), List.of("COMMUNITY_GRAPH"),
            List.of(
                sub("PERSONALIZED_FEED", "Interest-Based Personalized Feed"),
                sub("COMMUNITY_GRAPH", "Neighbor Discovery & Skill Matching")
            )
        ),
        new ModuleCatalogDef(
            MODULE_JOBS, "Jobs & Referrals", "LIFESTYLE_ENGAGEMENT", 27, null,
            List.of(), List.of("CPN"),
            List.of(
                sub("JOB_BOARD", "Resident Job Board & Referrals"),
                sub("CPN_NETWORK", "Professional Network, Mentorship, Freelance & Startups")
            )
        ),
        new ModuleCatalogDef(
            MODULE_TRIPS, "Community Trips", "LIFESTYLE_ENGAGEMENT", 28, null,
            List.of(), List.of(),
            List.of(
                sub("GROUP_TRIPS", "Community Trips & Itineraries"),
                sub("CARPOOL_COMMUTE", "Daily Carpooling & Airport Rides"),
                sub("SCHOOL_BUS", "School Bus Live Route Tracking")
            )
        ),
        new ModuleCatalogDef(
            MODULE_MANAKIT_TOOLS, "ManaKit Tools", "LIFESTYLE_ENGAGEMENT", 29, null,
            List.of(), List.of("MANAKIT", "MKIT"),
            List.of(
                sub("FINANCE_CALCS", "EMI/SIP, Bill Splitter & Staff Salary Calculators"),
                sub("HOME_UTILITY_CALCS", "Electricity, Fuel Mileage, Land Unit & Paint Estimators"),
                sub("PRODUCTIVITY_TOOLS", "QR Studio, Password Generator & Pomodoro Timer")
            )
        ),
        new ModuleCatalogDef(
            MODULE_MARKETPLACE, "Marketplace", "COMMERCE_SERVICES", 30, null,
            List.of(), List.of(),
            List.of(
                sub("RESIDENT_LISTINGS", "Buy, Sell, Wishlist & Orders"),
                sub("PROPERTY_CLASSIFIEDS", "Resident Rent, Sale & PG Listings"),
                sub("DONATIONS_LOST_FOUND", "Donations & Lost-and-Found"),
                sub("RESIDENT_AUCTIONS", "Community Item Auctions")
            )
        ),
        new ModuleCatalogDef(
            MODULE_COMMERCE, "Commerce", "COMMERCE_SERVICES", 31, null,
            List.of(), List.of(),
            List.of(
                sub("STOREFRONT_ORDERS", "Multi-Vendor Catalog, Cart & Order Tracking"),
                sub("MERCHANT_OPS", "Vendor Inventory, Flash Sales & Coupons"),
                sub("SETTLEMENTS_DISPUTES", "Commission Rules, Settlements & Returns")
            )
        ),
        new ModuleCatalogDef(
            MODULE_JEWELLERY, "Jewellery & Try-On", "COMMERCE_SERVICES", 32, null,
            List.of(), List.of(),
            List.of(
                sub("JEWELLERY_CATALOG", "Jewellery Storefronts & Wishlist"),
                sub("VIRTUAL_TRY_ON", "Virtual Try-On & Fit Profile"),
                sub("STORE_APPOINTMENTS", "In-Store & Home Try-On Appointments")
            )
        ),
        new ModuleCatalogDef(
            MODULE_GROUP_BUYING, "Group Buying", "COMMERCE_SERVICES", 33, null,
            List.of(), List.of(),
            List.of(
                sub("GROUP_DEALS", "Bulk Deals, Almost-Unlocked & Festival Deals"),
                sub("DEMAND_BOARD", "Resident Demand Pooling & Buying Groups"),
                sub("PICKUP_OPS", "Pickup Passes & QR Scanner Fulfillment")
            )
        ),
        new ModuleCatalogDef(
            MODULE_COMMUNITY_OFFERS, "Mana Deals & AdTech", "COMMERCE_SERVICES", 34, MODULE_COMMERCE,
            List.of(), List.of("DEALS", "ADTECH"),
            List.of(
                sub("MANA_DEALS", "Market Days, Partner Directory & Claims"),
                sub("ADTECH_CAMPAIGNS", "Hyperlocal Ad Campaigns & Advertiser Workspace"),
                sub("KIOSK_VOUCHERS", "Community Ad Inventory & Voucher Kiosks")
            )
        ),
        new ModuleCatalogDef(
            MODULE_FOOD_OS, "Food & Lifestyle", "COMMERCE_SERVICES", 35, null,
            List.of(), List.of("FRESH_KITCHEN", "DAILY_BASKET"),
            List.of(
                sub("RESTAURANTS_CHEFS", "Restaurants, Home Chefs & Catering"),
                sub("DINING_RESERVATIONS", "Clubhouse & Partner Table Reservations"),
                sub("FRESH_DAILY_BASKET", "Fresh Kitchen, Daily Basket & Recurring Subscriptions"),
                sub("RECIPES_PANTRY", "Smart Pantry, Recipes & Prep Dispatch")
            )
        ),
        new ModuleCatalogDef(
            MODULE_VENDOR_MANAGEMENT, "Vendor Management", "COMMERCE_SERVICES", 36, null,
            List.of(), List.of(),
            List.of(
                sub("VENDOR_ONBOARDING", "Vendor Directory, KYC & Categories"),
                sub("CONTRACTS_WORK_ORDERS", "Vendor Contracts, Work Orders & Payouts"),
                sub("VENDOR_PORTAL", "Vendor Self-Service Capacity & Settlements")
            )
        ),
        new ModuleCatalogDef(
            MODULE_SERVICE_PLATFORM, "Service Platform", "COMMERCE_SERVICES", 37, null,
            List.of(), List.of(),
            List.of(
                sub("SERVICE_CATALOG", "On-Demand Service Catalog & InstaHelp"),
                sub("SERVICE_REQUESTS", "Resident Requests & Technician Tracking"),
                sub("INTERIORS_MARKET", "Home Interiors Designers & Project Tracking")
            )
        ),
        new ModuleCatalogDef(
            MODULE_HOME_SERVICES, "Home Services, Pets & Vehicle Care", "COMMERCE_SERVICES", 38, MODULE_SERVICE_PLATFORM,
            List.of(MODULE_SERVICE_PLATFORM), List.of("DAILY_HELP", "PETS", "VEHICLE_CARE"),
            List.of(
                sub("DAILY_HELP", "Maid/Cook Discovery, Attendance, Leaves & Payouts"),
                sub("VEHICLE_CARE", "Society Car Wash & Detailing Subscriptions"),
                sub("PET_REGISTRY", "Pet Registry, Vaccinations & Reminders")
            )
        ),
        new ModuleCatalogDef(
            MODULE_ACADEMY, "Academy Hub", "EDUCATION_HEALTH", 39, null,
            List.of(), List.of(),
            List.of(
                sub("COURSES_CLASSES", "Community Classes & Hobby Courses"),
                sub("INSTRUCTOR_HUB", "Instructor Sessions, Attendance & Certificates")
            )
        ),
        new ModuleCatalogDef(
            MODULE_EDUCATION, "Education Institution ERP", "EDUCATION_HEALTH", 40, null,
            List.of(), List.of(),
            List.of(
                sub("ACADEMICS_LMS", "Admissions, Students, Attendance, Timetable, Exams & LMS"),
                sub("CAMPUS_OPS", "Library, Hostel, Transport, RFID & Parent Groups"),
                sub("INSTITUTION_FINANCE", "School Fees, Scholarships & SaaS Gate (31 Submodules)")
            )
        ),
        new ModuleCatalogDef(
            MODULE_HEALTH, "Health, Wellness & HealthGuard", "EDUCATION_HEALTH", 41, null,
            List.of(), List.of("HEALTHCARE", "HEALTHGUARD", "WELLNESS", "WELLNESS_BASKET"),
            List.of(
                sub("CLINICS_TELEHEALTH", "Clinics, Doctors, Labs, Pharmacy, ABHA & Video Consults"),
                sub("PREVENTIVE_WELLNESS", "Fitness, Workouts, Wearables, Food Journal & Wellness Basket"),
                sub("HEALTHGUARD_OPS", "Ambulance Dispatch, Responder Hub & Wearable Alerts")
            )
        ),
        new ModuleCatalogDef(
            MODULE_CPOS, "Property OS & CRM", "ENTERPRISE_ADMIN", 42, null,
            List.of(), List.of(),
            List.of(
                sub("PROPERTY_REGISTRY", "Units, Ownership, Occupancy & Document Vault"),
                sub("RENTALS_LEASES", "Leases, Rental Ledger & Move-In Tracking"),
                sub("REAL_ESTATE_CRM", "Leads Pipeline, Brokers, Portals, Drip & Approvals")
            )
        ),
        new ModuleCatalogDef(
            MODULE_HRM, "Workforce HRM & Payroll", "ENTERPRISE_ADMIN", 43, MODULE_ADMIN_HUB,
            List.of(), List.of(),
            List.of(
                sub("CORE_HR", "Employees, Org Chart, Shifts, Attendance & Leaves"),
                sub("PAYROLL_COMPLIANCE", "Payroll, Expenses, Assets, Audit & Statutory Compliance"),
                sub("TALENT_WORKFORCE", "Recruitment, Performance, Skill Passport & Contractors")
            )
        ),
        new ModuleCatalogDef(
            MODULE_ADMIN_HUB, "Admin Hub", "ENTERPRISE_ADMIN", 44, null,
            List.of(), List.of("ADMIN"),
            List.of(
                sub("COMMUNITY_SETUP", "Users, Bulk Upload, Roles, Presets & Module Settings"),
                sub("PRIVACY_AUDIT", "DPDP Privacy Hub, Deletion Requests, Retention & Audit Logs"),
                sub("PLATFORM_CONSOLE", "Email Templates, Payment Config, Localization, FinOps & Recovery")
            )
        )
    );

    public static final List<ModuleDef> ALL_MODULES = MODULE_CATALOG.stream()
            .map(c -> new ModuleDef(c.key(), c.label(), c.sortOrder()))
            .toList();

    public static final Map<String, ModuleCatalogDef> CATALOG_BY_KEY;
    public static final Map<String, String> MODULE_ALIASES;
    public static final Map<String, String> PERMISSION_TO_MODULE;
    public static final Map<String, List<String>> MENU_KEY_TO_MODULES;

    static {
        Map<String, ModuleCatalogDef> catalogMap = new LinkedHashMap<>();
        Map<String, String> aliasMap = new LinkedHashMap<>();
        for (ModuleCatalogDef def : MODULE_CATALOG) {
            catalogMap.put(def.key(), def);
            for (String alias : def.aliases()) {
                aliasMap.put(alias.toUpperCase(Locale.ROOT), def.key());
            }
        }
        CATALOG_BY_KEY = Collections.unmodifiableMap(catalogMap);
        MODULE_ALIASES = Collections.unmodifiableMap(aliasMap);

        Map<String, String> map = new HashMap<>();
        CommunityFeedPermissions.ALL.forEach(p   -> map.put(p, MODULE_COMMUNITY_FEED));
        SportsPermissions.ALL.forEach(p          -> map.put(p, MODULE_SPORTS));
        MarketplacePermissions.ALL.forEach(p     -> map.put(p, MODULE_MARKETPLACE));
        VisitorPermissions.ALL.forEach(p         -> map.put(p, MODULE_VISITORS));
        GuardPermissions.ALL.forEach(p           -> map.put(p, MODULE_GUARDS));
        ParkingPermissions.ALL.forEach(p         -> map.put(p, MODULE_PARKING));
        NoticeBoardPermissions.ALL.forEach(p     -> map.put(p, MODULE_NOTICES));
        AmenityPermissions.ALL.forEach(p         -> map.put(p, MODULE_BOOKINGS));
        HelpdeskPermissions.ALL.forEach(p        -> map.put(p, MODULE_HELPDESK));
        PollingPermissions.ALL.forEach(p         -> map.put(p, MODULE_POLLS));
        JobsPermissions.ALL.forEach(p            -> map.put(p, MODULE_JOBS));
        EventPermissions.ALL.forEach(p           -> map.put(p, MODULE_EVENTS));
        AdminPermissions.ALL.forEach(p           -> map.put(p, MODULE_ADMIN_HUB));
        map.put(AdminPermissions.VIEW_FINANCE, MODULE_FINANCE_MGMT);
        map.put(AdminPermissions.MANAGE_FINANCE, MODULE_FINANCE_MGMT);
        map.put(AdminPermissions.MANAGE_TREASURY, MODULE_FINANCE_MGMT);
        ServicePlatformPermissions.ALL.forEach(p -> map.put(p, MODULE_SERVICE_PLATFORM));
        HomeServicePermissions.ALL.forEach(p     -> map.put(p, MODULE_HOME_SERVICES));
        CommercePermissions.ALL.forEach(p        -> map.put(p, MODULE_COMMERCE));
        FoodPermissions.ALL.forEach(p            -> map.put(p, MODULE_FOOD_OS));
        VendorPermissions.ALL.forEach(p          -> map.put(p, MODULE_VENDOR_MANAGEMENT));
        HealthPermissions.ALL.forEach(p          -> map.put(p, MODULE_HEALTH));
        PERMISSION_TO_MODULE = Collections.unmodifiableMap(map);

        Map<String, List<String>> menuMap = new HashMap<>();
        menuMap.put("community-feed", List.of(MODULE_COMMUNITY_FEED));
        menuMap.put("safety", List.of(MODULE_VISITORS, MODULE_SAFETY));
        menuMap.put("smart-gates", List.of(MODULE_VISITORS, MODULE_SAFETY));
        menuMap.put("emergency", List.of(MODULE_EMERGENCY));
        menuMap.put("child-approvals", List.of(MODULE_EMERGENCY, MODULE_VISITORS, MODULE_SAFETY));
        menuMap.put("commute", List.of(MODULE_TRIPS));
        menuMap.put("calendar", List.of(MODULE_EVENTS));
        menuMap.put("notices", List.of(MODULE_NOTICES));
        menuMap.put("mana-pay", List.of(MODULE_FINANCE_MGMT, MODULE_PAYMENTS));
        menuMap.put("recharge", List.of(MODULE_PAYMENTS, MODULE_FINANCE_MGMT));
        menuMap.put("amenity-booking", List.of(MODULE_BOOKINGS));
        menuMap.put("vehicle-care", List.of(MODULE_HOME_SERVICES));
        menuMap.put("parking", List.of(MODULE_PARKING, MODULE_VISITORS));
        menuMap.put("helpdesk", List.of(MODULE_HELPDESK));
        menuMap.put("maintenance-dues", List.of(MODULE_FINANCE_MGMT));
        menuMap.put("supplier-quotations", List.of(MODULE_VENDOR_MANAGEMENT, MODULE_COMMUNITY_MGMT));
        menuMap.put("bills-autopay", List.of(MODULE_FINANCE_MGMT));
        menuMap.put("my-money", List.of(MODULE_PERSONAL_FINANCE, MODULE_FINANCE_MGMT));
        menuMap.put("cpos", List.of(MODULE_CPOS));
        menuMap.put("visitors", List.of(MODULE_VISITORS));
        menuMap.put("discover", List.of(MODULE_DISCOVER));
        menuMap.put("health", List.of(MODULE_HEALTH));
        menuMap.put("health-buddy", List.of(MODULE_HEALTH));
        menuMap.put("healthguard", List.of(MODULE_HEALTH));
        menuMap.put("insurance", List.of(MODULE_INSURANCE));
        menuMap.put("sports", List.of(MODULE_SPORTS));
        menuMap.put("events", List.of(MODULE_EVENTS));
        menuMap.put("movies", List.of(MODULE_ENTERTAINMENT));
        menuMap.put("trips", List.of(MODULE_TRIPS));
        menuMap.put("kitty-party", List.of(MODULE_SOCIAL_CIRCLES));
        menuMap.put("social-circles", List.of(MODULE_SOCIAL_CIRCLES));
        menuMap.put("social-hub", List.of(MODULE_SOCIAL_CIRCLES));
        menuMap.put("social-hub-discover", List.of(MODULE_SOCIAL_CIRCLES));
        menuMap.put("social-hub-invitations", List.of(MODULE_SOCIAL_CIRCLES));
        menuMap.put("social-hub-create", List.of(MODULE_SOCIAL_CIRCLES));
        menuMap.put("manakit-tools", List.of(MODULE_MANAKIT_TOOLS));
        menuMap.put("split-bill", List.of(MODULE_FINANCE_MGMT, MODULE_PERSONAL_FINANCE));
        menuMap.put("pets", List.of(MODULE_HOME_SERVICES));
        menuMap.put("polls", List.of(MODULE_POLLS));
        menuMap.put("surveys", List.of(MODULE_POLLS));
        menuMap.put("property-listings", List.of(MODULE_CPOS, MODULE_MARKETPLACE));
        menuMap.put("marketplace", List.of(MODULE_MARKETPLACE));
        menuMap.put("deals", List.of(MODULE_COMMUNITY_OFFERS));
        menuMap.put("food", List.of(MODULE_FOOD_OS));
        menuMap.put("fresh-kitchen", List.of(MODULE_FOOD_OS));
        menuMap.put("daily-basket", List.of(MODULE_FOOD_OS));
        menuMap.put("wellness-basket", List.of(MODULE_FOOD_OS, MODULE_HEALTH));
        menuMap.put("academy", List.of(MODULE_ACADEMY));
        menuMap.put("education", List.of(MODULE_EDUCATION));
        menuMap.put("group-buying", List.of(MODULE_GROUP_BUYING));
        menuMap.put("home-services", List.of(MODULE_HOME_SERVICES));
        menuMap.put("jobs", List.of(MODULE_JOBS));
        menuMap.put("professional-network", List.of(MODULE_JOBS));
        menuMap.put("governance", List.of(MODULE_GOVERNANCE));
        menuMap.put("fixed-deposits", List.of(MODULE_FINANCE_MGMT, MODULE_PERSONAL_FINANCE));
        menuMap.put("digital-gold", List.of(MODULE_FINANCE_MGMT, MODULE_PERSONAL_FINANCE));
        menuMap.put("mutual-funds", List.of(MODULE_FINANCE_MGMT, MODULE_PERSONAL_FINANCE));
        menuMap.put("loans", List.of(MODULE_FINANCE_MGMT, MODULE_PERSONAL_FINANCE));
        menuMap.put("jewellery", List.of(MODULE_JEWELLERY));
        menuMap.put("inventory", List.of(MODULE_COMMUNITY_MGMT));
        menuMap.put("inventory-management", List.of(MODULE_COMMUNITY_MGMT));
        menuMap.put("procurement", List.of(MODULE_COMMUNITY_MGMT));
        menuMap.put("maintenance", List.of(MODULE_MAINTENANCE, MODULE_COMMUNITY_MGMT));
        menuMap.put("audit", List.of(MODULE_COMMUNITY_MGMT));
        menuMap.put("resource-booking", List.of(MODULE_BOOKINGS, MODULE_COMMUNITY_MGMT));
        menuMap.put("expenses", List.of(MODULE_FINANCE_MGMT));
        menuMap.put("invoices", List.of(MODULE_FINANCE_MGMT));
        menuMap.put("budget", List.of(MODULE_FINANCE_MGMT));
        menuMap.put("reports", List.of(MODULE_FINANCE_MGMT));
        menuMap.put("admin", List.of(MODULE_ADMIN_HUB));
        MENU_KEY_TO_MODULES = Collections.unmodifiableMap(menuMap);
    }

    public static String resolveCanonicalKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return rawKey;
        }
        String normalized = rawKey.trim().toUpperCase(Locale.ROOT);
        return MODULE_ALIASES.getOrDefault(normalized, normalized);
    }

    public static String getModuleForPermission(String permissionKey) {
        return PERMISSION_TO_MODULE.get(permissionKey);
    }

    /**
     * Checks whether a UI menu key is permitted given the user's enabled canonical modules.
     * Unmapped keys (e.g. account/privacy utilities) remain allowed.
     */
    public static boolean isMenuEnabledForModules(String menuKey, java.util.Collection<String> enabledModules) {
        if (menuKey == null || menuKey.isBlank()) {
            return true;
        }
        List<String> requiredModules = MENU_KEY_TO_MODULES.get(menuKey.trim().toLowerCase(Locale.ROOT));
        if (requiredModules == null || requiredModules.isEmpty()) {
            return true;
        }
        if (enabledModules == null || enabledModules.isEmpty()) {
            return false;
        }
        java.util.Set<String> enabledCanonical = enabledModules.stream()
                .filter(k -> k != null && !k.isBlank())
                .map(ModuleConstants::resolveCanonicalKey)
                .collect(java.util.stream.Collectors.toSet());
        return requiredModules.stream()
                .map(ModuleConstants::resolveCanonicalKey)
                .anyMatch(enabledCanonical::contains);
    }
}
