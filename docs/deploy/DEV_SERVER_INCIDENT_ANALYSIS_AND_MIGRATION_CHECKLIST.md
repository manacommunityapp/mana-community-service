# Dev server incidents (2026-12-05): root causes and a checklist for the next server move

This documents every issue found while chasing a single symptom reported by a real
user ("can't log in") on `dev.manacommunityhub.com`, across both `mana-community-service`
and `mana-community-app`. Several of these are infrastructure/config issues that will
recur immediately if this app is ever moved to a new host, region, or container platform
without deliberate action. The checklist at the bottom is written to be run top-to-bottom
on day one of any future server migration.

## Why this doc exists

Four unrelated-looking symptoms (random 502s, a double login call, "admin can't log in",
noisy benign error logs) all traced back to the same underlying pattern: **infrastructure
configuration that existed only on the live server, was never captured in version control,
and drifted silently from what anyone intended.** None of these were application logic bugs
in the sense of "wrong business logic" — they were deploy/runtime configuration gaps that
only became visible under specific conditions (a user with many permissions, a slow network,
a stale browser cache). That combination makes them exactly the kind of bug that reappears
after a server migration, because a migration is when hand-tuned, undocumented server state
is most likely to be lost or rebuilt incorrectly from memory.

---

## Issue 1 — nginx was serving a stale build directory

**Symptom:** A real fix (login double-submit guard) was merged to `develop` and the GitHub
Actions "Frontend Deployment (Develop)" workflow reported success, repeatedly — yet the
live site never changed.

**Root cause:** nginx's `root` for `dev.manacommunityhub.com` pointed at `/var/www/mana-community`
(a directory last written from a `main`-branch build days earlier). The deploy workflow was
correctly building and copying every fresh `develop` build into a *different* directory,
`/var/www/mana-community-dev`, which nginx never read. Every "successful" deploy for weeks
had silently gone nowhere.

**Why it's a migration risk:** the nginx vhost was hand-edited directly on the server at some
point (likely during initial setup) and never matched the `root` path the deploy pipeline
assumed. Nothing anywhere asserted "nginx's root == the deploy pipeline's target dir" — they
just happened to agree, until they didn't, with zero alerting.

**Fix:** corrected `root` to `/var/www/mana-community-dev`, reloaded nginx. Snapshotted the
*actual* live config into the repo (`mana-community-app` PR #463, `deploy/nginx/dev-server-live.conf`)
since it had never been tracked and had diverged from the existing "reference" config in
`deploy/nginx/mana-community-dev.conf`.

**Prevent on next server:**
- [ ] Have the deploy workflow itself assert the target directory and the live `root` agree —
      e.g. `curl` the just-deployed `/version.json` through nginx at the end of the deploy job
      and fail the job if it doesn't match the commit just built.
- [ ] Generate nginx's vhost file from the tracked config in the repo at provisioning time
      (`scp`/`cp` it into place as part of server setup), not by hand-editing a fresh Debian
      default and improvising from there.
- [ ] Never leave two "reference" nginx configs in the repo that both claim to describe the
      same server (`mana-community-dev.conf` vs. the newly added `dev-server-live.conf`) without
      reconciling them — pick one as authoritative and delete or clearly mark the other as
      aspirational/unused.

## Issue 2 — `index.html` had no cache header, hiding fixes behind the browser's own cache

**Symptom:** even after the `root` fix above, a brand-new browser tab served a pre-fix page —
confirmed via `transferSize: 0` (served entirely from disk cache, no network request at all).

**Root cause:** nginx sent no `Cache-Control` on `index.html` / the SPA-fallback route. Chrome's
heuristic caching (and every other browser's) can cache a document with no explicit directive
for a long time based on its `Last-Modified` age. Since the hashed `/assets/*.js` files already
change name every build, there's no reason to ever cache `index.html` itself.

**Why it's a migration risk:** this is purely a server-config gap, with no signal anywhere
that it's missing — a page loads "successfully" either way. It will be absent by default on
any newly provisioned nginx unless someone explicitly adds it.

**Fix:** added `location = /index.html { add_header Cache-Control "no-cache, no-store, must-revalidate"; }`.

**Prevent on next server:**
- [ ] Bake a `no-cache` (or `no-store`) directive for the SPA entry document into whatever
      template/script provisions nginx — never rely on remembering to add it by hand.
- [ ] For any new static host (even if it's S3 + CloudFront, or a different web server
      entirely), explicitly set: `index.html` → never cached; `/assets/*` (hashed filenames)
      → cached aggressively, `immutable`. This is a property of the *deploy architecture*, not
      of nginx specifically, so it must be re-derived for whatever serves static files next.

## Issue 3 — nginx's default proxy buffers were too small for some API responses

**Symptom:** intermittent 502 "Bad Gateway" on `POST /api/auth/login`, for one specific real
user, reproducible and recurring — nginx error log: `upstream sent too big header while
reading response header from upstream`.

**Root cause:** the backend's login response sets three cookies (`access_token`,
`refresh_token`, `XSRF-TOKEN`). For a user with many roles/permissions the response header
block exceeded nginx's small (4k/8k) default `proxy_buffer_size`/`proxy_buffers`. nginx
discarded the backend's own valid `200` response and returned a 502 to the client — the
backend's own access log showed `200` for the exact same request nginx logged as a 502.

**Why it's a migration risk:** nginx's buffer defaults are small on purpose (they're fine for
the overwhelming majority of responses) and nobody tunes them until something this specific
breaks. A fresh nginx install on a new server starts back at the same small defaults.

**Fix:** raised `proxy_buffer_size 16k; proxy_buffers 4 16k; proxy_busy_buffers_size 32k;`
on the `/api/` proxy block.

**Prevent on next server:**
- [ ] Carry these three `proxy_buffer*` directives into any new nginx config for this app's
      API proxy block — they are not optional defaults, they are a requirement of this app's
      response shape (see Issue 4; the real long-term fix was shrinking the response, but the
      buffer headroom should stay as defense-in-depth regardless).
- [ ] If the next server's reverse proxy is NOT nginx (e.g. Caddy, Traefik, an ALB), explicitly
      check its equivalent header/buffer size limit before assuming it's "fine by default."

## Issue 4 — JWT embedded a full permissions list, overflowing the browser's per-cookie limit

**Symptom:** the actual "admin can't log in" bug, hiding behind Issue 3's 502s the whole time.
After the buffer fix, login reliably returned `200` — but the very next request
(`/api/users/me`) came back `401 Full authentication is required`, every single time, only
for this user.

**Root cause:** `JwtTokenProvider` embedded the user's full `permissions` claim (a JSON array
of permission strings) into the access-token JWT. For a user with a broad role (admin,
multi-community), that claim alone pushed the `access_token` cookie to **~4,600 bytes** —
over the ~4096-byte limit every browser enforces per cookie. The cookie was silently dropped
client-side; no error, no console warning, nothing in any log on either side, because from
the server's point of view it sent a perfectly valid `Set-Cookie` header and got a `200`.

Critically, the claim was **unused dead weight**: `JwtAuthenticationFilter` already
recomputes effective permissions fresh from the DB on every request via
`RolePermissionService`, and the frontend gets permissions from `/users/me`, never by
decoding the JWT. The claim existed, cost nothing to the backend's own logic, and quietly
broke login for exactly the users with the most permissions — the hardest group to reproduce
against in a quick smoke test, since most test/seed accounts have few permissions.

**Why it's a migration risk:** this isn't infra at all — it's an app-level bug that any new
server inherits unchanged. It's listed here because it was *masked* by Issue 3 on this
server, and a new server with a correctly-sized nginx buffer from day one would surface this
bug immediately and loudly instead — which is actually the right outcome, but worth knowing
in advance rather than being surprised by a "new" issue after a migration "fixed" the 502s.

**Fix:** stopped embedding `permissions` in the JWT (PR #361, `mana-community-service`).

**Prevent on next server (and everywhere else):**
- [ ] Treat "does this JWT/cookie stay well under 4KB for the most-privileged real user, not
      just the seed/test user" as a required check before shipping any change to token claims.
- [ ] Add a cheap regression guard: a test that mints a token for a user with every permission
      in the system and asserts the serialized cookie stays under some byte budget (e.g. 3KB,
      leaving headroom).
- [ ] General principle for this codebase: don't put anything in a JWT claim that isn't
      actually read back out of the JWT somewhere. If `RolePermissionService` is the source of
      truth for permissions, the JWT has no business also carrying them.

## Issue 5 — a backend SQL bug silently referenced the wrong table/column names

**Symptom:** a recurring `bad SQL grammar` WARN in `FmOpsDashboardService`, every 5 minutes.

**Root cause:** the scheduled snapshot query referenced `communities`/`community_id`; the
real table/column are `community`/`id` (per the actual migration, `V592`).

**Why it's a migration risk:** not server-specific, but worth including: this kind of bug is
invisible until someone actually reads the logs, and a server migration is exactly the moment
people stop watching logs closely (everyone's attention is on "did the move work").

**Fix:** corrected the query; added a unit test (PR #356, merged).

**Prevent on next server:**
- [ ] After any migration, actually tail the application log for the first hour, not just
      check "is it up" — scheduled-job errors like this one are silent to uptime checks.

## Issue 6 — a benign client disconnect was logged as ERROR with a full stack trace

**Symptom:** `AsyncRequestNotUsableException` / `ClientAbortException` logged at ERROR with a
stack trace whenever a client's connection dropped mid-response (flaky mobile network,
navigating away, etc.) — routine, not a server bug, but indistinguishable from a real crash
in log-based alerting.

**Fix:** added a specific `@ExceptionHandler` for this exception at DEBUG level, ahead of the
generic fallback (PR #358, merged).

**Prevent on next server:**
- [ ] If log-volume/error-rate alerting is ever wired up (it should be, eventually), this is
      exactly the kind of noise that causes false-positive pages. Keep this handler in place;
      don't let a future "clean up the exception handlers" pass accidentally remove it.

## Issue 7 — logout leaves a couple of already-in-flight requests to fail loudly (WARN) after the fact

**Symptom:** `GET /api/auth/communities` → 403 and `GET /api/users/me` → 401, logged at WARN,
immediately after a logout.

**Root cause:** requests already in flight before the user clicked "Logout" complete after the
server-side session is invalidated. Already harmless on the frontend (both call sites swallow
the error silently, no user-visible effect) — flagged but not fixed; see open question below.

**Prevent on next server:** not a server issue; if addressed, it'd be an `AbortController` on
logout in `AuthContext.tsx`/`Layout.tsx`, independent of hosting.

---

## General pattern across Issues 1–4

In order: a config file existed only on the server (1) → a missing header existed only as an
absence, nowhere documented (2) → a tuning parameter was a default nobody had reason to
question (3) → an app bug was large enough to matter only for the server's most real-world
condition, a high-permission user, and was hidden by (3) until (3) was fixed (4). None of
these would show up in a basic smoke test with a fresh low-permission test account on a
freshly provisioned server that "just works" on day one — they all require either real
production-shaped data (a user with many permissions) or the passage of time (a stale browser
cache, a slow deploy drift). That's precisely why they're dangerous for a server migration:
migrations get smoke-tested with exactly the kind of simple, low-privilege, fresh-state check
that would pass cleanly on a server carrying all four of these latent bugs.

## Server migration checklist (run this, top to bottom, on the new server)

**Before cutover:**
- [ ] Provision nginx (or whatever reverse proxy) from the tracked config file
      (`deploy/nginx/dev-server-live.conf` / its prod equivalent), not from a fresh distro
      default edited by hand. If no tracked config exists for the target environment, write
      one *before* touching the live server, and treat the live edit as "apply the file", not
      "improvise then maybe write it down later."
- [ ] Confirm the reverse proxy's `root`/static-file-serving path matches, byte-for-byte, the
      path the deploy pipeline (CI/CD) actually writes builds to. Don't eyeball it — run the
      deploy once and `curl` `/version.json` (or equivalent) through the public URL and assert
      the commit hash matches what you just pushed.
- [ ] Confirm `index.html` (or your SPA's entry document) is served with
      `Cache-Control: no-cache, no-store, must-revalidate`, and that hashed static assets are
      served with a long, `immutable` cache lifetime. Test this with a *second* deploy, not the
      first — the bug only shows up when an old cached copy exists to compare against.
- [ ] Set `proxy_buffer_size 16k; proxy_buffers 4 16k; proxy_busy_buffers_size 32k;` (or your
      proxy's equivalent) on the API proxy block from day one.
- [ ] Re-run `UnifiedJwtSecurityTest` (or add the byte-budget regression test from Issue 4 if it
      doesn't exist yet) before considering the migration done.
- [ ] Verify environment-specific config (`application-<profile>.yaml`, systemd env files,
      `.env`) for: DB host/port/name, Redis host, JWT secret, cookie `secure`/`same-site`/
      `domain` settings, backend port (dev vs. prod must stay distinct), JVM heap flags sized
      to the new host's actual RAM (see `deploy/backend.service`'s comment on a prior
      Metaspace OOM on a memory-constrained host).
- [ ] Confirm DNS for the new host resolves correctly and that dev/prod (if both exist) point
      at genuinely different hosts, not the same one with path-based separation that's easy to
      cross-wire.

**Immediately after cutover:**
- [ ] Do a real login with a high-permission test account (not just a low-privilege seed user)
      and confirm the very next authenticated request succeeds — this is the only check that
      would have caught Issue 4 directly.
- [ ] Tail both the reverse proxy's error log and the application's own log for the first hour
      — don't rely on uptime/health-check monitoring alone (it would have missed every single
      issue in this document).
- [ ] From a browser with no prior cache (or with cache explicitly cleared), load the site and
      confirm the served build's version/commit matches what was just deployed.
