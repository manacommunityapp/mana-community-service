# Mana Education: implementation status and pending work

Updated: 2026-12-02

## Git location

- Backend (`mana-community-service`): `codex/education-admin-module` committed and merged into local `main` (`V615`–`V623`, 10 controllers, 11 services, `EducationModuleFixesTest`). Not yet pushed to `origin`.
- Web (`mana-community-app`): Complete 10-tab education workspace and full `educationService.ts` + Vitest parity test (`src/services/__tests__/educationService.test.ts`) implemented on `codex/sports-multiregister-unregister-status` (uncommitted alongside unrelated existing files).
- Mobile (`mana-community-mobile`): Complete 10-tab education workspace (`app/education/index.tsx`, `components/education/*`) and full `services/educationService.ts` implemented on `codex/sports-multiregister-unregister-status` (uncommitted alongside unrelated existing files).

## Implemented across backend, web, and mobile

- **Backend (`mana-community-service`)**: Complete native Education ERP across `V615`–`V623` (institution onboarding for `SCHOOL`/`COLLEGE`, branches, verification, academic setup, admissions/transfers, guardians/consent, ID cards, documents, attendance, timetable, homework/assignments, exams/marks/grading/report cards, certificates, virtual classrooms, question bank, lesson plans, fee structures/installments/scholarships/invoices/Razorpay payments/refunds/expenses/separate `EDUCATION_INSTITUTION` ledger, library, hostel, transport/GPS, visitors, inventory, canteen, RFID/biometric device events + `SecurityConfig` permit + RLS context, payroll, dashboards, notifications, parent groups, alumni, placements, sports leagues, marketplace, Mana Buddy, and V623 fail-closed RLS + cross-community `SECURITY DEFINER` helpers).
- **Web (`mana-community-app`)**: `EducationHub.tsx` + 5 modular panels (`EducationStudentPanel`, `EducationAcademicsPanel`, `EducationFinancePanel`, `EducationCampusPanel`, `EducationCommunityPanel`) and `educationService.ts` covering all non-hardware backend endpoints (verified 2/2 by `educationService.test.ts`).
- **Mobile (`mana-community-mobile`)**: `app/education/index.tsx` + 5 modular panels (`components/education/*`) and `services/educationService.ts` covering all non-hardware backend endpoints (`npx tsc --noEmit` exit 0, `educationService.test.ts` 2/2).

## Pending work before pilot / production

### 1. Apply and validate database migrations (`V615`–`V623`)
- Apply migrations `V615` through `V623` in a disposable or staging PostgreSQL database.
- Verify all foreign keys, partial unique indexes (`uq_education_daily_attendance`), `SECURITY DEFINER` cross-community functions, and fail-closed RLS policies against real Postgres queries.

### 2. Run full integration, security, and CI test suites
- Add live-PostgreSQL + `MockMvc`/Spring Security integration tests covering all 10 controllers, cross-community/cross-institution boundaries, guardian-child consent, teacher allocations, and idempotent payment/refund callbacks (`EducationModuleFixesTest` currently uses mocked `JdbcTemplate`/repositories).
- Re-run the full backend CI test suite (an earlier full-repo run stalled on `TamperResistantAuditLogTest`), plus web Vitest/Playwright tests and mobile UI tests.

### 3. Configure and validate external providers
- Configure Spring AI `ChatClient` for Mana Buddy (currently returns 503 when unconfigured).
- Validate Razorpay order, signature, partial payment, duplicate callback, refund processing, and failed-refund paths in gateway test mode (or add Cashfree adapter if required).
- Integrate payroll payout disbursement with a bank/payment provider (currently records payout reference and posts ledger entry without transferring funds).
- Integrate marketplace order payment capture/settlement (currently records order state and payment reference only).
- Integrate actual GPS, RFID, and biometric hardware/vendor connectors pushing into `/api/education/institutions/{id}/campus/device-events` and transport location endpoints.
- Wire S3 media upload pickers in web/mobile forms for verification evidence, student documents, and placement resumes (forms currently accept uploaded media UUIDs).
- Verify SMS, push, email, and in-app notification delivery and retry behavior.

### 4. SaaS commercialization & module reuse decisions
- **Institution SaaS subscriptions & billing** (ChatGPT §17: plan configuration, module/student-count pricing, billing, renewal reminders, subscription analytics) is not implemented.
- Decide whether to keep standalone `education_sports_*`, `education_marketplace_*`, and `education_transport_*` tables/APIs or bridge them with existing Mana Sports, Commerce/Marketplace, and SchoolBus modules.
- **EduSys ERP integration** (`education_external_mapping`, `education_sync_log`) is intentionally not built (pure-native Mana ERP path).

### 5. Product, data-governance & git delivery
- Review minor data privacy/consent, biometric/RFID/GPS retention, cross-community alumni/marketplace moderation, and finance reconciliation.
- Separate, commit, and merge the web (`mana-community-app`) and mobile (`mana-community-mobile`) education changes from `codex/sports-multiregister-unregister-status` onto dedicated feature branches / `main`.
- Push `mana-community-service` `main` (and `codex/education-admin-module` if needed) to `origin` after CI sign-off.
