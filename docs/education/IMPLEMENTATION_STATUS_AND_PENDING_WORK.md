# Mana Education: implementation status and pending work

Updated: 2026-12-02

## Git status

All Education ERP & EduSys core parity changes (excluding external vendor credentials/infra) are implemented across:
- **Backend (`mana-community-service`)**: Migrations `V615`–`V635` active (`V636`–`V637` deferred `SELECT 1;` placeholders on working tree alongside `@ConditionalOnProperty(name="app.education.edusys.enabled", matchIfMissing=false)`), `EducationPdfRenderer`, `EducationCacheConfig` + `EducationReadCache`, `EducationNotificationDeliveryListener` (`AFTER_COMMIT` + `@Async`), `EducationPaymentGatewayAdapter` (`CASHFREE` primary + `RAZORPAY`), `EducationBillingScheduler`, `EducationModuleGateService`, 10 active REST controllers + gated `EducationEduSysController`, 13 services, `EducationModuleFixesTest`, `EducationControllersWebMvcTest`, `EducationEduSysServiceTest` (including in-process `HttpServer` TCP test), `FrontendBackendContractSyncTest`, and `EducationLivePostgresIntegrationTest`.
- **Web (`mana-community-app`, `main`)**: 10-tab multilingual (`en/te/hi/ta/kn/mr`) workspace (`EducationHub.tsx` + `PublicAdmissionForm.tsx` + `PublicInstitutionMicrosite.tsx` + `EducationEduSysIntegrationPanel.tsx` + `EducationS3UploadField.tsx` + modular panels), `educationService.ts`, `src/services/__tests__/educationService.test.ts` (API parity suite), and `e2e/education/education-erp.spec.ts` (`[mocked-api]` + `LIVE_API_URL` `[live-backend]` smoke checks).
- **Mobile (`mana-community-mobile`, `main`)**: 10-tab multilingual (`en/te/hi/ta/kn/mr`) screen (`app/education/index.tsx` + `services/educationOfflineQueue.ts` + `services/educationI18n.ts` + `EducationS3UploadPicker.tsx` + modular panels) and `services/educationService.ts`.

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
- **Spring AI `ChatClient`**: Configure AI model provider & API keys so Mana Buddy answers live and `draftMcqs` / `draftLessonPlan` / `explainReportCard` use the live LLM instead of the structured template fallback.
- **Razorpay / Cashfree checkout / webhooks / refunds end-to-end**: Wire live gateway credentials & webhook secrets for sandbox/production checkout, partial payments, and refund settlement.
- **Bank payroll payouts**: Connect staff payroll `PAY` execution to an actual bank/payout rail (currently records `paymentReference` and posts ledger entry).
- **Marketplace payment capture & settlement**: Connect Education Marketplace orders / Mana Commerce bridged listings to live gateway payment capture/split settlement.
- **Hardware GPS / RFID / biometric connectors**: Connect physical bus GPS trackers and campus gate RFID/biometric devices to `/campus/device-events` and transport `/locations`.
- **Live S3 CORS & bucket verification**: Web/Mobile S3 upload pickers (`EducationS3UploadField`, `EducationS3UploadPicker`) are now wired across verification, student documents/photos, digital diary, event gallery, LMS learning materials, and placement resumes; verify live S3 presigned uploads against staging/prod buckets.
- **SMS / push / email verification**: Test live delivery and retries via `UnifiedNotificationService` providers.

### 2. Live PostgreSQL & end-to-end integration validation
- Local PostgreSQL (`localhost:5432`) is reachable, but requires a SCRAM password (`DB_PASSWORD` env var) not present in offline shell sessions (so `EducationLivePostgresIntegrationTest` skips unless `DB_PASSWORD` is exported, or fails closed when `REQUIRE_LIVE_POSTGRES=true`).
- Run once with your local DB password to repair any prior failed `617` row and migrate through `V639`:
  `$env:DB_PASSWORD="<your-pg-password>"; .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local" "-Dspring-boot.run.arguments=--app.flyway.repair-on-startup=true"`
- Run live Postgres RLS + `V615`–`V639` verification (`REQUIRE_LIVE_POSTGRES=true`), unmocked `LIVE_API_URL` Web Playwright E2E, Mobile EAS runtime smoke tests, and confirm official EduSys vendor API docs before enabling live EduSys connector mode (`endpointsVerified=true`).
- Full consolidated trackers: [07-education-erp-pending-and-rollout.md](file:///D:/Application/applications/mana%20community/documents/pending/07-education-erp-pending-and-rollout.md) and [08-education-production-cutover-checklist.md](file:///D:/Application/applications/mana%20community/documents/pending/08-education-production-cutover-checklist.md).

## Suggested next enhancements status (beyond P0–P2 scope, V626–V632)

All 9 originally suggested enhancements plus the remaining post-P2 upgrades have core Web, Mobile, Backend, and SQL implementations in `V626`–`V632`:
1. **Print-ready PDF exports**: Fee Receipts, Term Report Cards, Certificates, Hall Tickets, Question Papers, Consolidated Section Marks, and **Exam Seating Charts** (`V632`).
2. **Offline-first Mobile Attendance Queue**: AsyncStorage queue (`educationOfflineQueue.ts`) with `/attendance/sync-batch`.
3. **Hostel / Mess / Transport / Canteen Recurring Billing Automation**: `education_recurring_billing_plans` expanded to support `'CANTEEN'` in `V632` + `EducationBillingScheduler`.
4. **Substitute Teacher & Clash Swap Board**: Free-slot finder & `/substitutions`.
5. **Alumni Mentorship Booking & Endowments**: Mentorships + endowment campaigns & public network pledges.
6. **Parent/Student Safety & Consent Center**: Minor-safety toggles & authorized pickup delegate OTP/contacts.
7. **Automated Overdue Dunning & Late-Fee Rules**: Configurable grace periods, flat/percent late fees, and daily scheduler.
8. **AI-Assisted Teaching & Progress Tools (`ChatClient` + fallback)**: MCQ drafting, lesson-plan drafting, **Report Card Progress Explainer** (`/explain`, `V632`), and **OMR Batch Evaluation** (`/omr-evaluate`, `V632`).
9. **Modular Ecosystem Bridging, Moderation & Analytics**: Mana Sports & Mana Events bridges (`V628`–`V631`), **Mana Commerce (`commerce_product_id`) & Mana SchoolBus (`schoolbus_route_id`) bridges (`V632`)**, **Cross-Community Moderation & Abuse Reporting (`V632`)**, and **30-Day Time-Series & Cohort Analytics charts (`V632`)**.
