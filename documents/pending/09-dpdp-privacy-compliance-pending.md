# DPDP Privacy and Compliance — Pending Work

> **Status:** Outstanding workstream. The backend progress report remains a draft pending legal review. Engineering implementation is not a legal opinion, compliance certification, or production sign-off.
>
> **Source:** `mana-community-service/DPDP_PROGRESS.md` and the backend changes merged to local `main` in commit `cb096e8c` on 2026-12-03.
>
> **Verification:** Maven was unavailable when the latest backend changes were made, so the commit has not had a successful compile or test run. Treat those code changes as unverified until CI/build tooling is available.

## Implemented in the backend, pending verification

- [ ] Compile and run the relevant backend unit/integration tests for the DPDP changes.
- [ ] Verify consent grant/revoke behavior, audit history, idempotency, and withdrawal email in an authenticated environment.
- [ ] Verify data-rights submission, officer notification, requester acknowledgement, and status-change emails.
- [ ] Verify privacy notice version/date/language validation and acceptance version alignment.
- [ ] Verify production startup fails when grievance officer contact configuration is incomplete, and contact endpoint returns no placeholders.
- [ ] Confirm optional processing actually stops after withdrawal across every consuming service.

## P0 — Production and legal blockers

- [ ] Obtain and verify the real grievance officer name, monitored mailbox, organization name, and registered address.
- [ ] Configure production values: `APP_DPO_EMAIL`, `APP_PRIVACY_GRIEVANCE_OFFICER_NAME`, `APP_PRIVACY_GRIEVANCE_OFFICER_ADDRESS`, and `APP_PRIVACY_ORGANIZATION_NAME`. Production startup intentionally fails if these are absent or invalid.
- [ ] Assign an owner to monitor the grievance mailbox and approve the response procedure and applicable timeline; do not use an unverified SLA.
- [ ] Have qualified counsel review the Privacy Notice, Terms of Use, and Breach Runbook before publication or compliance claims.
- [ ] Review Aadhaar collection and storage against applicable Aadhaar/UIDAI requirements; then decide whether to remove or scope-limit the field.
- [ ] Validate the published privacy notice against approved processing purposes, data categories, recipients, retention, rights, and contact details.

## P1 — Consent, rights requests, and user experience

- [ ] Audit every optional processing pipeline for consent checks, including marketing dispatch and any future analytics.
- [ ] Confirm Settings saves consent changes to the backend and that the banner choices sync for authenticated users.
- [ ] Align web and mobile notice text and acceptance UI with `APP_PRIVACY_NOTICE_VERSION`; the backend endpoint validates metadata, not client-rendered text.
- [ ] Confirm the biometric enrollment screen presents separate, explicit consent before calling the consent-gated API in every active client.
- [ ] Add an admin UI for reviewing and processing data-rights requests; current processing support is API-only.
- [ ] Design and implement the nomination workflow after legal/product requirements are approved.
- [ ] Add durable email delivery, retries, and delivery audit for privacy messages. Current email sending is best-effort and does not prove delivery.
- [ ] Add the verified grievance contact to the mobile footer and decide whether a dedicated public grievance page is required.
- [ ] Review privacy emails and request wording with counsel; response target dates are operational placeholders until legal review confirms timelines.

## P1 — Security and operational readiness

- [ ] Test that no optional analytics or marketing processing runs before the relevant consent is granted.
- [ ] Verify email content escaping and delivery behavior in the deployed email provider; confirm that no placeholder mailbox receives personal data.
- [ ] Perform a breach-response tabletop exercise using `BREACH_RUNBOOK.md`.
- [ ] Connect breach-runbook triggers to the incident-management system and assign on-call ownership.
- [ ] Confirm the current Data Protection Board contact/portal and notification steps when authoritative details are available.
- [ ] Configure the production hCaptcha site/secret keys and confirm signup CAPTCHA is enabled; avoid deploying development/test keys.

## P2 — Legal-policy validation

- [ ] Validate data-retention periods against actual business and legal requirements.
- [ ] Confirm cross-border processing and data-transfer requirements for AWS, Anthropic, and other processors.
- [ ] Confirm applicable language/accessibility requirements and publish reviewed translations if required.
- [ ] Validate data-category classifications and legal bases with counsel rather than relying on draft classifications in the progress report.
- [ ] Confirm the applicable rights-request acknowledgement and resolution timelines under current rules; remove provisional claims until approved.

## Suggested completion order

1. Secure counsel-approved notice text and verified grievance contact details.
2. Configure production contact values and resolve the backend compile/test gate.
3. Verify consent lifecycle and rights-request email flows end to end.
4. Close web/mobile parity, admin workflow, and notification-delivery gaps.
5. Complete breach exercise, incident integration, retention/transfer review, and final legal sign-off.

**Do not mark this workstream complete until legal review and operational evidence are recorded.**
