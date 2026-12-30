# Pilot go-live checklist

Start small, prove that societies are kept apart, then widen. Do not move to the next stage while a line is open.

## Who takes part

| Part | Purpose |
|---|---|
| Pilot society | Real residents, guards and office. Uses Community and Gate only. |
| Check society | A second society with test records only. Used to prove neither side sees the other. |
| Personal account | One account with no society. Used to prove it sees public pages and nothing else. |

Portals in use: Resident, Operations, Community Admin and Platform Admin.

## Stage 1: before anyone is invited

- [ ] The backend, then the web app and the four portals, are released from the same day's `develop`.
- [ ] Production runs with the `prod` profile and its own secrets.
- [ ] Database backup taken, and one restore tried.
- [ ] Gate and SOS: one visitor and one SOS go from start to finish on real phones.
- [ ] Modules outside Community and Gate are off for the pilot society.
- [ ] The society check (below) passes on the released version.
- [ ] Legal texts (privacy notice, consent, grievance contact) are filled in.
- [ ] A named person answers problems, with a phone number the society has.

## Society check

Sign in as a resident, a guard and an administrator of the pilot society, and with the personal account. For each:

- [ ] Asking for the check society's notices, visitors, tickets, bills, contacts, events and staff is refused.
- [ ] Choosing the check society in the request header is refused.
- [ ] Opening one of its records by number is refused or not found.
- [ ] The personal account sees no society's records at all.
- [ ] A payer cannot refund their own payment, and a refund cannot be made for another society.
- [ ] Repeated wrong passwords are slowed down (`RATE_LIMIT_ENABLED` and `AUTH_RATE_LIMIT_ENABLED` are on).

Automated scanners such as OWASP ZAP: run the active scan on a throwaway copy with test data, never on dev or production. It submits forms and creates records.

## Kept off until the sign-off arrives

| Feature | Setting (all off by default in production) | Needed first |
|---|---|---|
| Kitty savings rounds, contributions, payouts and reminders | `KITTY_LEDGER_ENABLED` | Written legal opinion (chit funds, prize chits, payment rules, KYC, tax) |
| Bank mandates and automatic payments | `BANK_MANDATES_ENABLED` | Provider mandate product, and a tested cancel |
| Refunds through Cashfree or Razorpay | `GATEWAY_REFUNDS_ENABLED` | One live payment, refund and repeated notice checked end to end |
| Fitbit and Google Fit | Off while `FITBIT_CLIENT_ID` and `GOOGLE_FIT_CLIENT_ID` are empty | Provider approval and a privacy review |
| SOS raised by a watch on its own | No setting: a reading only notifies the wearer | Clinical and operations sign-off, then a code change |
| Fresh in a new city | `FRESH_NEW_CITY_ENABLED` | Suppliers and delivery agreed |
| Auctions, public vendor list, video consultations | Answer "not available" | A provider and agreed requirements |

While provider refunds are off, a refund that was started waits. **Turning the setting on sends every waiting refund.** If the office pays one back by hand in the meantime, close it first or the resident is paid twice.

## Stage 2: first two weeks

- [ ] Look at the pilot figures weekly: activation, tickets per 100 residents, time to first reply, payment success.
- [ ] A dash means nothing was recorded, not zero.
- [ ] Repeat the society check after every release.

**Stop the pilot at once if** anyone sees another society's data, an SOS is not delivered, or money is taken or returned wrongly.

## Stage 3: widen

- [ ] Two weeks without a stop, and the figures meet the limits agreed before the start.
- [ ] Add one module or one society at a time, not both.
