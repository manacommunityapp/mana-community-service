# Mana Education: implementation status and pending work

Updated: 2026-12-02

## Git location

- Backend feature branch: `codex/education-admin-module` (worktree `D:\Application\applications\mana community\mana-community-service\.claude\worktrees\education-admin-module`), consolidated and merged into local `main` (not pushed to remote).
- Companion client repositories (`mana-community-app` and `mana-community-mobile`) contain uncommitted MVP education UI and API clients on their current working branches (`codex/sports-multiregister-unregister-status`).

## Implemented across backend and clients

### Backend (`mana-community-service`)
- **Administration & Academic Setup (`V615`, `EducationAdminController`/`Service`)**: Institution onboarding (enabled for `SCHOOL` and `COLLEGE` communities), multi-branch management, verification with media evidence and `SUPER_ADMIN` review, member roles, academic years, departments, courses, classes, sections, curricula, syllabus units, calendar events, teacher allocations, admissions, and transfers.
- **Student & Parent Management (`V616`, `EducationStudentController`/`Service`)**: Student profiles, multiple guardians with consent (`ACCEPT`/`DECLINE`/`REVOKE`), multi-child parent lookup, digital ID cards with SHA-256 verification tokens, document repository + review, daily attendance (using `V617` partial unique index `WHERE timetable_entry_id IS NULL`, with optional `enrollmentId` resolution), academic records, parent-staff messaging, and transfer history.
- **Academic Operations & Mana Buddy (`V617`, `EducationAcademicOperationsController`/`Service`, `EducationBuddyController`/`Service`)**: Timetable with lock-guarded conflict checks, timetable-entry attendance, homework/assignments/submissions/grading, examinations, grading scales, report cards, certificates, virtual classrooms (external HTTPS join links), question bank, lesson plans, and context-grounded Mana Buddy endpoint (`ChatClient`).
- **Finance & Accounting (`V618`, `V621`, `EducationFinanceController`/`Service`, `EducationLedgerPostingListener`)**: Fee structures, lines, installments, scholarships/concessions, Razorpay order/signature/refund flows, shared `finance_invoice` and `general_ledger_entry` isolation (`fund_owner_type = 'EDUCATION_INSTITUTION'`, including refund invoice synchronization), expenses, dues, and summary reports.
- **Campus Operations (`V619`, `V621`, `EducationCampusController`/`Service`)**: Library books/loans, hostel rooms/allocations, transport routes/vehicles/assignments/GPS records, campus visitors, inventory/movements, canteen checkout/order payment rules, RFID/biometric device registration and authenticated event ingestion (`SecurityConfig` permit + transaction-local RLS context), and staff compensation/payroll runs.
- **Dashboards, Notifications, Community, Ecosystem (`V620`, `V622`, `V623`)**: Parent and student dashboards, persisted `education_notifications` + `UnifiedNotificationService` orchestration, parent groups (accessible to both guardians and active institution members), alumni profiles and cross-community `NETWORK` connections, placement employers/jobs/applications, inter-institution sports leagues/matches, education marketplace listings/orders, fail-closed PostgreSQL RLS across `V615`–`V623`, and `SECURITY DEFINER` helpers for verified cross-community alumni/marketplace/league reads.
- **Unit Verification**: `EducationModuleFixesTest` (5 mocked unit tests covering onboarding, attendance upsert/enrollment resolution, refund sync to `finance_invoice`, device-event auth/RLS context, parent-group visibility, and cross-community helpers) — **5/5 passing**.

### Web (`mana-community-app`) & Mobile (`mana-community-mobile`) MVP
- Added MVP 6-tab workspace (`overview`, `students`, `attendance`, `academics`, `fees`, `family`) and typed API services:
  - Web: `src/app/components/education/EducationHub.tsx`, `src/services/education/educationService.ts`, `src/app/routes.tsx`, `src/app/components/commons/layout/Layout.tsx` (`npm run type-check` passing).
  - Mobile: `app/education/index.tsx`, `app/education/_layout.tsx`, `services/educationService.ts` (`npx tsc --noEmit` passing).

## Pending work before pilot / production

### 1. Apply and validate database migrations (`V615`–`V623`)
- Apply migrations `V615` through `V623` in a disposable or staging PostgreSQL database.
- Verify all foreign keys, partial unique indexes (`uq_education_daily_attendance`), `SECURITY DEFINER` cross-community functions, and fail-closed RLS policies against real Postgres queries.
- Confirm existing migration version history in the target environment before deployment.

### 2. Complete P1/P2 web & mobile client screens
- Both `mana-community-app` and `mana-community-mobile` currently cover only the 6-tab P0 MVP workspace.
- Remaining client screens to build and wire end to end: institution verification evidence upload/review, guardian consent UI, digital ID card QR/verification, student document upload/review, homework/assignments/submissions, exams/marks/report cards, certificates, virtual classrooms, Mana Buddy chat UI, transport GPS tracker, library/hostel/canteen/campus devices/payroll, parent groups, alumni networking, placements, sports leagues, marketplace checkout, and fee Razorpay checkout/refund status.
- Commit and branch the uncommitted education changes in `mana-community-app` and `mana-community-mobile` (currently sitting alongside unrelated work on `codex/sports-multiregister-unregister-status`).

### 3. Run full automated, integration, and security tests against PostgreSQL
- `EducationModuleFixesTest` uses mocked `JdbcTemplate` and repositories; live-PostgreSQL integration tests, `MockMvc`/Spring Security authorization tests across all 10 education controllers, and migration smoke tests remain to be added.
- Re-run the full repository test suite in a stable CI environment (earlier full-repo run stalled on `TamperResistantAuditLogTest`).
- Verify institution/community ledger isolation, cross-community RLS (`education_public_alumni_network`, `education_verified_institution_name`), and idempotent payment/refund callbacks with real database queries.

### 4. Configure and validate external providers
- Configure and validate the Spring AI `ChatClient` provider for Mana Buddy (returns 503 when unconfigured).
- Validate Razorpay order, signature, partial payment, duplicate callback, refund processing, and failed-refund paths in gateway test mode (note: ChatGPT spec referenced Cashfree, while backend implements Razorpay).
- Integrate payroll payout disbursement with a bank/payment provider (currently records payout reference and posts ledger entry without transferring funds).
- Integrate marketplace order payment capture/settlement (currently records order state and payment reference only).
- Integrate actual GPS, RFID, and biometric hardware/vendor protocols to push into `/api/education/institutions/{id}/campus/device-events` and transport location endpoints.
- Verify SMS, push, email, and in-app notification delivery and retry behavior in configured environments.

### 5. SaaS commercialization & module reuse decisions (from ChatGPT spec)
- **Institution SaaS subscriptions & billing** (ChatGPT §17: plan configuration, module-based / student-count pricing, billing, renewal reminders, subscription analytics) is **not implemented** and needs backend + UI if required for commercial launch.
- Decide whether to keep standalone `education_sports_*`, `education_marketplace_*`, and `education_transport_*` tables/APIs or bridge them with existing Mana Sports, Commerce/Marketplace, and SchoolBus modules.
- **EduSys ERP integration** (`education_external_mapping`, `education_sync_log`) is intentionally not built (pure-native Mana ERP path); revisit only if an OEM/API partnership with EduSys is pursued.

### 6. Product, data-governance & git delivery
- Review guardian/student role behavior and consent for student accounts, marketplace purchases, alumni network visibility, resumes, and parent groups.
- Confirm privacy and retention policies for minors’ academic records, attendance, hashed biometric/RFID credentials, location history, and uploaded documents.
- Review financial reports, reconciliation, refunds, payroll approvals, and audit trails with an institution finance operator.
- Push local `main` (and `codex/education-admin-module` if needed) to `origin` after CI/staging sign-off.
