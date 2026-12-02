# Mana Education: implementation status and pending work

Updated: 2026-12-02

## Git status

All Education ERP & EduSys core parity changes (excluding external provider integrations) are implemented across:
- **Backend (`mana-community-service`, `main`)**: Migrations `V615`–`V627`, `EducationPdfRenderer`, 10 REST controllers, 11 services (bridged with `SportsTournamentService` and `EventService`), `EducationModuleFixesTest` (15 tests), `EducationControllersWebMvcTest`, and `FrontendBackendContractSyncTest`.
- **Web (`mana-community-app`, `main`)**: 10-tab workspace (`EducationHub.tsx` + 7 modular panels including `EducationExtendedPanel.tsx` & `EducationEnhancementsPanel.tsx`), full `educationService.ts`, and `src/services/__tests__/educationService.test.ts` (API parity suite across all controllers).
- **Mobile (`mana-community-mobile`, `main`)**: 10-tab screen (`app/education/index.tsx` + `services/educationOfflineQueue.ts` + 7 modular panels under `components/education/*`) and full `services/educationService.ts`.

Note: Pre-existing unrelated uncommitted files on `codex/sports-multiregister-unregister-status` in `mana-community-app` and `mana-community-mobile` were left untouched and excluded from `main`.

## Newly completed (P0, P1, P2 & SaaS completeness)

- **LMS Study Materials & Interactive Auto-Graded Quizzes (`V624`)**: Course/section materials (`NOTE`, `LINK`, `VIDEO_LINK`, `SLIDES`, `DOCUMENT`), quiz builder linked to `question_bank`, student-safe question fetch (strips `answer_key` for non-staff), and auto-graded quiz attempts.
- **Rich Institution Analytics**: `GET /api/education/institutions/{institutionId}/reports/analytics` covering 30-day attendance rate, exam average & quiz counts, fee collection rate, library/hostel/transport utilization, and jobs/internships on Web and Mobile overview.
- **Public & Institution Scholarship Programs (`V624`)**: `INSTITUTION` and `NETWORK` scholarship programs, student application flow, staff review (`SHORTLISTED`/`AWARDED`/`REJECTED`), and automatic `education_student_fee_awards` credit when awarded within the institution.
- **Inter-School & Inter-College Sports + Standings (`V624`)**: `SCHOOL`, `COLLEGE`, and `OPEN` league divisions, participant listing, join/accept UI, match scoring, and computed standings table.
- **Placements & Internships**: Full employer -> job/internship (`INTERNSHIP` employment type) -> apply -> applicant review workflow across Web and Mobile.
- **Inter-Community Education Network Feed (`V624`)**: Cross-community verified institution announcements/events/best-practices/competitions/seminars and comment threads.
- **Institution SaaS Plans & Billing (`V624`–`V625`, ChatGPT §17)**: Seeded `FREE_PILOT`, `STANDARD`, and `CAMPUS_PRO` tiers with student/branch quota checks, `MONTHLY`/`ANNUAL` switching, subscription invoices, and SaaS renewal checks.
- **EduSys Admission CRM, Merit Lists & Bulk Student Import (`V625`)**: Pre-admission enquiry pipeline (`NEW` -> `ENROLLED`), merit list publishing with ranked applicant entries, and JSON batch student import bounded by SaaS quotas.
- **EduSys Health, Pre-School Activity & Pickup OTP Safety (`V625`)**: Student medical profiles (allergies, blood group, vaccinations, emergency contacts), Pre-School daily meal/nap/mood logs, and SHA-256 OTP issuance & verification for safe guardian gate pickup.
- **EduSys Leave Approvals, Staff Attendance & Support Helpdesk (`V625`)**: Student/staff leave request approvals, daily staff attendance tracking, and institution helpdesk ticketing.
- **EduSys OBE (CO/PO), Exam Logistics & Printable Documents (`V625`)**: Course Outcomes (`CO`), Program Outcomes (`PO`), CO-PO correlation matrix mapping, Exam Hall Ticket issuance, Exam Reevaluation requests/review (auto-updating exam marks when approved), and printable `HTML`/structured Report Cards, Certificates, and Fee Receipts.
- **EduSys Automated Campus Dues, Bus Route Stops & Marketplace Tutors/Reviews (`V625`)**: Auto-generating overdue library fine fee invoices, ordered transport bus stops, private tutor directory (cross-community RLS for verified institutions), and verified marketplace reviews.
- **Official Binary PDF Generator (`EducationPdfRenderer`, `V626`)**: Standards-compliant `application/pdf` downloads for Fee Receipts, Report Cards, Certificates, and Exam Hall Tickets across Web and Mobile.
- **Offline-First Mobile Attendance Sync Queue (`V626`)**: `AsyncStorage` + `@react-native-community/netinfo` local attendance queue on Mobile (`services/educationOfflineQueue.ts`) with automatic flush on reconnect and idempotent backend batch sync (`/attendance/sync-batch`).
- **Automated Hostel / Mess / Transport Recurring Billing & Overdue Dunning (`V626`)**: Period-idempotent recurring billing plans (`education_recurring_billing_plans` / `runs`) + configurable grace days & flat/percent late-fee dunning rules (`education_fee_dunning_rules`) queuing overdue parent notices.
- **Substitute-Teacher Swap Finder (`V626`)**: Clash-free & leave-aware candidate lookup (`/substitutions/candidates`) and `education_teacher_substitutions` assignments.
- **Alumni Mentorship Scheduling & Endowments (`V626`)**: Mentor slot requests/status updates (`education_alumni_mentorships`) plus cross-community verified endowment fundraising & pledges (`education_endowment_campaigns` / `pledges`).
- **Granular Minor-Safety & Pickup Delegate Controls (`V626`)**: Per-student privacy/safety toggles (`education_student_safety_controls`) and authorized pickup delegate management (`education_pickup_delegates`).
- **AI / Syllabus-Assisted MCQ & Lesson-Plan Drafting (`V626`)**: Uses Spring AI `ChatClient` when configured (`AI_GENERATED`) with structured `SYLLABUS_TEMPLATE_DRAFT` fallback and optional auto-save into `education_question_bank` and `education_lesson_plans`.
- **Direct Mana Sports & Mana Events Bridge (`V627`)**: `education_sports_tournament_links` and `education_community_event_links` bridge schools/colleges directly into existing `sports_tournament` (`SportsTournamentService`) and `event_community` (`EventService`, including ticketing, sponsors, cultural events, budgets, and photo gallery), with direct Web (`/sports`, `/events`, `/event-register/:id`) and Mobile (`/sports/tournament/:id`, `/tabs/events`) navigation.
- **Web & Mobile UI Parity + `@WebMvcTest` Suite**: Full Web/Mobile UI parity across all 10 tabs plus `EducationControllersWebMvcTest` covering all 10 Education controllers.

## Startup failure fix

- The supplied startup log reported `Schema-validation: missing column [fund_owner_id] in table [finance_invoice_aud]`. `FinanceInvoice` maps four owner/linkage fields, but the Envers audit table had not been updated.
- Added `V627__finance_invoice_audit_fund_ownership.sql` to add and backfill all four audit columns. The existing main branch uses migrations through V626, so this fix is V627.
- Apply V627, then restart the application. Runtime confirmation is pending; Maven is unavailable in this environment and the offline Maven wrapper did not complete.
## Pending work (Intentionally deferred external integrations & live infra)

### 1. External provider integrations (explicitly excluded from this pass)
- **Spring AI `ChatClient`**: Configure AI model provider & API keys so Mana Buddy answers live instead of returning `503`.
- **Razorpay checkout / webhooks / refunds end-to-end**: Wire interactive Razorpay Web/Mobile SDK modal & test webhooks/partial payments/refunds in gateway test mode.
- **Bank payroll payouts**: Connect staff payroll `PAY` execution to an actual bank/payout rail (currently records `paymentReference` and posts ledger entry).
- **Marketplace payment capture & settlement**: Connect Education Marketplace orders to live gateway payment capture/split settlement.
- **Hardware GPS / RFID / biometric connectors**: Connect physical bus GPS trackers and campus gate RFID/biometric devices to `/campus/device-events` and transport `/locations`.
- **S3 media upload pickers**: Replace manual `mediaId` UUID text fields in verification, student document, resume, and learning material forms with Web/Mobile S3 upload pickers.
- **SMS / push / email verification**: Test live delivery and retries via `UnifiedNotificationService` providers.

### 2. Live PostgreSQL & end-to-end integration validation
- `psql` and Docker are not installed in the current local environment, so `V615`–`V626` have not yet been executed against a live PostgreSQL server.
- Run Flyway `V615`–`V626` on staging/Testcontainers Postgres and add live-DB integration tests verifying composite FKs, `uq_education_daily_attendance`, fail-closed RLS, `SECURITY DEFINER` cross-community helpers, and Spring Security role boundaries.
- Run Playwright Web E2E and Mobile integration tests, and push local `main` branches to `origin` after CI sign-off.
- Optional future upgrades: Excel/CSV client-side `.xlsx` parser into `bulkImportStudents`, direct OMR/barcode sheet scanning, full NBA/NAAC CO-PO attainment analytics charts, and horizontal bridging decisions for Mana Sports / Commerce / SchoolBus.

## Suggested next enhancements (beyond current P0–P2 scope)

1. **Print-ready PDF exports**: Printable PDF generators for Fee Receipts, Term Report Cards, Bonafide/Transfer Certificates, and Hall Tickets / Exam Seating Charts.
2. **Offline-first Mobile Attendance Queue**: Local SQLite/AsyncStorage queue with conflict-safe sync when teachers mark attendance in low-connectivity classrooms.
3. **Hostel Fee & Mess Billing Automation**: Auto-generate monthly hostel/transport/canteen invoices into `education_fee_invoices`.
4. **Substitute Teacher & Clash Swap Board**: Suggested free-slot finder when a teacher is on leave.
5. **Alumni Mentorship Booking & Donations**: Slot scheduling with mentors (`available_to_mentor = true`) and verified school endowment campaigns.
6. **Parent/Student Safety & Consent Center**: Granular toggles for directory visibility, photo release, transport live-tracking sharing, and digital exit/gate-pass OTPs for pickups.
7. **Automated Overdue Dunning & Late-Fee Rules**: Configurable grace periods, late-fee slabs, and scheduled reminder notifications.
8. **AI-Assisted Teaching Tools (once `ChatClient` is active)**: Auto-draft lesson plans, generate MCQs from syllabus units into `education_question_bank`, and explain student report-card progress to guardians.
9. **Modular Ecosystem Bridging**: Decide whether to bridge `education_sports_*`, `education_marketplace_*`, and `education_transport_*` with horizontal Mana Sports, Commerce, and SchoolBus modules or keep them education-native.
