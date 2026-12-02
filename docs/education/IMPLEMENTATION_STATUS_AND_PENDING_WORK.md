# Mana Education: implementation status and pending work

Updated: 2026-12-02

## Git status

All Education ERP & EduSys core parity changes (excluding external provider integrations) are implemented across:
- **Backend (`mana-community-service`, `main`)**: Migrations `V615`–`V631`, `EducationPdfRenderer`, `EducationCacheConfig` + `EducationReadCache`, `EducationNotificationDeliveryListener` (`AFTER_COMMIT` + `@Async`), `EducationPaymentGatewayAdapter` (`CASHFREE` primary + `RAZORPAY`), `EducationBillingScheduler`, `EducationModuleGateService`, 10 REST controllers, 12 services, `EducationModuleFixesTest` (24 tests), `EducationControllersWebMvcTest`, and `FrontendBackendContractSyncTest`.
- **Web (`mana-community-app`, `main`)**: 10-tab multilingual (`en/te/hi/ta/kn/mr`) workspace (`EducationHub.tsx` + `PublicAdmissionForm.tsx` + `PublicInstitutionMicrosite.tsx` + `EducationS3UploadField.tsx` + 9 modular panels including `EducationP1ParityPanel.tsx` & `EducationP2ConsolidationPanel.tsx`), full `educationService.ts`, and `src/services/__tests__/educationService.test.ts` (API parity suite across all controllers).
- **Mobile (`mana-community-mobile`, `main`)**: 10-tab multilingual (`en/te/hi/ta/kn/mr`) screen (`app/education/index.tsx` + `services/educationOfflineQueue.ts` + `services/educationI18n.ts` + `EducationS3UploadPicker.tsx` + 9 modular panels including `EducationP1ParityPanel.tsx` & `EducationP2ConsolidationPanel.tsx`) and full `services/educationService.ts`.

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
- **Direct Mana Sports & Mana Events Bridge (`V628`, renumbered to avoid `V627` `finance_invoice_aud` collision)**: `education_sports_tournament_links` and `education_community_event_links` bridge schools/colleges directly into existing `sports_tournament` (`SportsTournamentService`) and `event_community` (`EventService`, including ticketing, sponsors, cultural events, budgets, and photo gallery), with direct Web (`/sports`, `/events`, `/event-register/:id`) and Mobile (`/sports/tournament/:id`, `/tabs/events`) navigation.
- **P0 Correctness & Architectural Unblockers (`V629`)**:
  - `UNIVERSITY` community & institution onboarding enabled in `EducationAdminService.onboard` and Web/Mobile onboarding forms.
  - Expanded `education_institution_members.role` (`VARCHAR(30)`) with `PRINCIPAL`, `FINANCE_OFFICER`, `TRANSPORT_MANAGER`, `LIBRARIAN`, and `WARDEN` enforced across Admin, Academics, Finance, Campus, Student, Career, and Ecosystem services (plus Web/Mobile role selectors).
  - Cross-community multi-child parent/student dashboards and notification inbox/read via `SECURITY DEFINER` PostgreSQL helpers (`education_parent_dashboard_children`, `education_student_dashboard_profiles`, `education_user_notifications`, `education_mark_notification_read`) so apartment residents can view linked children across external school tenants without weakening RLS.
  - Moved `EducationDashboardService.notifyParents` external notification delivery out of the DB transaction via `EducationNotificationDeliveryEvent` + `EducationNotificationDeliveryListener` (`@Async("notificationExecutor")` + `@TransactionalEventListener(phase = AFTER_COMMIT)`).
  - Added fail-open Redis `@Cacheable` / `@CacheEvict` via `EducationCacheConfig` + `EducationReadCache` on read-heavy section timetables (`education:timetable`) and academic calendars (`education:calendar`), strictly invoked after caller authorization checks.
- **P1 High-Value EduSys Parity, Shared Payment Adapter & S3 Upload Pickers (`V630`)**:
  - **Bulk Academic-Year Student Promotion**: `POST/GET /institutions/{id}/promotions` (`PROMOTE` & `GRADUATE`) with enrollment transitions and `education_student_promotions` audit history.
  - **Client-side CSV (`papaparse`) & Server Excel (`.xlsx` via `poi-ooxml`) Bulk Import**: `POST /institutions/{id}/students/bulk-import-file` + client-side CSV preview on Web and `expo-document-picker` upload on Mobile.
  - **Public Admission Enquiry Portal + 1-Click Conversion**: Unauthenticated `GET/POST /api/education/public/institutions/{code}(/enquiries)` via `SECURITY DEFINER` helpers, Web route `/education/apply/:code` (`PublicAdmissionForm.tsx`), and `POST /institutions/{id}/enquiries/{enquiryId}/convert` 1-click Enquiry → Student conversion.
  - **QR Bus Boarding / Drop-off Logs**: HMAC-signed student bus QR (`GET /campus/students/{studentId}/transport-qr`), QR/manual boarding logger (`POST /campus/transport/vehicles/{vehicleId}/boarding`) triggering parent notifications, and history feed (`education_transport_boarding_logs`).
  - **OBE CO-PO Attainment Calculations**: `GET /institutions/{id}/courses/{courseId}/obe-attainment` computing NBA/NAAC 3-level direct attainment & correlation-weighted PO projections.
  - **Invigilator Allocation & Exam PDFs**: Clash-checked `education_exam_invigilators` CRUD + printable Question Paper PDF (`/examinations/{examId}/question-paper/pdf`, answer keys excluded) and Consolidated Section Marks Sheet PDF (`/sections/{sectionId}/consolidated-marks/pdf`).
  - **Scheduled Monthly Billing & Daily Dunning Cron Jobs**: `EducationBillingScheduler` (`@Scheduled` 1st of month 02:00 IST recurring billing; daily 08:30 IST overdue dunning) iterating verified institutions via `education_verified_institution_tenants()` with per-transaction RLS tenant context.
  - **Unified Payment Gateway Adapter (`CASHFREE` Primary + `RAZORPAY`)**: `EducationPaymentGatewayAdapter` aligns Web, Mobile, and Backend on `CASHFREE` as primary platform gateway (matching `react-native-cashfree-pg-sdk` & `PaymentConfigService`) while preserving `RAZORPAY` compatibility; exposed via `GET /finance/checkout-options`.
  - **S3 Upload Pickers Wired**: Added `EDUCATION` to Web `mediaService.ts` and Mobile `types/api.ts`, and wired `EducationS3UploadField` (Web) and `EducationS3UploadPicker` (Mobile) into verification evidence and student documents.
- **P2 Ecosystem Consolidation (`V631`)**:
  - **Horizontal Mana Sports, Mana Events, Ticketing & Gallery Bridge (Zero Parallel Tables)**: Added `POST/GET /institutions/{id}/events/{eventId}/ticket-categories` writing directly into horizontal `manacommunity.event_ticket_categories` and `POST/GET /institutions/{id}/events/{eventId}/gallery` writing directly into horizontal `manacommunity.event_gallery_item` (with S3 upload pickers), alongside `V628` `SportsTournamentService` and `EventService` bridging.
  - **Multilingual (i18n)**: 6-language Education localization (`English`, `తెలుగు`, `हिन्दी`, `தமிழ்`, `ಕನ್ನಡ`, `मराठी`) via `educationI18n.ts` persisted in `localStorage` (Web) and `AsyncStorage` (Mobile) with header language switchers.
  - **Digital Diary**: `education_digital_diary_entries` & `education_digital_diary_acks` (`POST/GET /institutions/{id}/diary`, `POST /institutions/{id}/diary/{entryId}/acknowledge`) with S3 worksheet/circular attachments, async parent notifications, and parent digital signature/acknowledgments.
  - **Public Institution Micro-site (Guest View)**: Unauthenticated `GET /api/education/public/institutions/{code}/microsite` via `SECURITY DEFINER` helpers aggregating courses, bridged Mana Events & Ticketing links, horizontal Event Gallery photos, bridged Mana Sports tournaments, and aggregate counts — rendered at Web `/education/school/:code` (`PublicInstitutionMicrosite.tsx`).
  - **Module-Level SaaS Feature Gating**: `EducationModuleGateService` (`GET /institutions/{id}/modules`, `PUT /institutions/{id}/modules/overrides`) resolving plan modules (`FREE_PILOT`/`STANDARD`/`CAMPUS_PRO`) layered with per-institution `module_overrides` and enforcing `402 PAYMENT_REQUIRED` when gated.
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
- Local PostgreSQL (`localhost:5432`) is reachable, but requires a SCRAM password (`DB_PASSWORD` env var) not present in this shell session (and Docker is not installed locally). Static composite-FK and duplicate-version checks across `V615`–`V629` passed (and resolved a `V627` version collision by renumbering the Sports/Events bridge to `V628` and P0 helpers to `V629`).
- Run once with your local DB password to repair any prior failed `617` row and migrate through `V629`:
  `$env:DB_PASSWORD="<your-pg-password>"; .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local" "-Dspring-boot.run.arguments=--app.flyway.repair-on-startup=true"`
- Add live-DB integration tests verifying composite FKs, `uq_education_daily_attendance`, fail-closed RLS, `SECURITY DEFINER` cross-community helpers, and Spring Security role boundaries.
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
