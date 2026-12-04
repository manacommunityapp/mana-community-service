# CPN and CPOS service audit

## Deployment status

The repository does not show these services being deployed by its GitHub Actions. The existing root CI workflow tests the root Maven project; the main, prod, and develop deployment workflows package and transfer the root `target/*.jar`. Service-only pushes are now excluded from those root deployment workflows. None builds or deploys `services/cpn-service` or `services/cpos-service`.

CPN has a standalone Dockerfile and a local Compose stack. CPOS had no container build or deployment configuration. This establishes that the checked-in automation does not deploy either service; it cannot prove whether an operator deployed them manually or through infrastructure outside this repository. Confirming live status requires checking the host/container platform and its service inventory.

The root Maven project remains independent. Each service has its own POM and is built directly by the new service workflow, so the main application’s artifact and release remain separate.

## Build and security checks

`.github/workflows/cpn-cpos-ci.yml` independently runs Maven `verify` for each POM, builds each container, scans its image for high and critical vulnerabilities, secrets, and misconfiguration, and reviews dependency changes in pull requests.

Both service POMs use the root project’s Spring Boot parent version and Java 21. CPOS now has a non-root container image. Redis and Elasticsearch remain disabled because neither service currently wires them into application behavior; CPN’s local Compose stack no longer starts unused, unsecured infrastructure.

## Configuration and secrets

Neither service accepts a built-in database password, JWT signing key, or permissive CORS origin. Required values are supplied through service-specific environment variables. `application-prod.yml` enables PostgreSQL TLS verification, suppresses detailed error responses, keeps health details private, and uses production logging levels.

CPN JWT signing requires `CPN_JWT_SECRET`, a base64-encoded random key of at least 32 bytes. Database URLs and usernames/passwords, CORS origins, and CPOS API Basic Auth credentials are also required. The `.env.example` files contain placeholders only; they are not deployable credentials.

The CPN servlet context path was removed because its controllers already include `/api/v1`; keeping both prefixes produced duplicate `/api/v1/api/v1/...` URLs. Its Docker health check and security matcher now use the controller paths directly.

## Frontend integration

The checked-in `mana-community-app` frontend has no calls to the standalone CPN routes (`/api/v1/cpn/...`) or CPOS routes (`/api/v1/cpos/{ai,finance,occupancy,ownership,properties}`). Its CPOS portal integration page calls `/api/v1/cpos/crm/leads/inbound` on the main backend, which is handled by the main service’s CRM controller, not `cpos-service`.

CPN issues its own JWTs; CPOS currently requires HTTP Basic credentials. Neither contract is wired into the main frontend’s API client. Therefore the main frontend is not integrated with these two standalone services. The separate service APIs remain backend-only until a client integration and token/authentication contract are implemented and verified.

## Required deployment inputs

Use separate credentials and databases for CPN and CPOS. Production values are passed to the services through the matching `CPN_*` or `CPOS_*` environment variables. Set `*_DB_SSLROOTCERT_FILE` to the managed PostgreSQL CA certificate; the production profile requires certificate-verified TLS. The supplied production Compose files bind only to loopback so a configured TLS reverse proxy can be placed in front of them. Do not copy `.env.example` to production unchanged.
