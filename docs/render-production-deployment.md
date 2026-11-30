# Render production deployment from main

## Prepared change and baseline

Prepared on chore/render-production-deployment from origin/main
1b6917b2da621ca0093727b547b86504957fae96 (PR #28, Preferences V11).
No live Render settings, databases, DNS, frontend or CI workflows were changed.
Do not merge the old chore/render-backend branch: it is an older application tree.
Its backend/Dockerfile is reused verbatim; application.properties already matches
its deployment configuration except for the new PORT support.

The multi-stage image builds with Maven 3.9/Temurin 21 and runs on Temurin 21 JRE.
Spring Boot 4.1.2 and pom.xml target Java 21. Docker invokes Maven directly, not the
wrapper. The wrapper distribution remains unchanged. The image builds the existing
worksync-0.0.1-SNAPSHOT.jar and starts the normal WorksyncApplication via java -jar.
No bootstrap is executed. Tests are run separately with clean verify; the reused
Docker build skips test execution and is not a substitute for that verification.

## Render settings (operator changes after PR approval)

- Repository: kelvincharlow/Worksync; runtime: Docker; deploy branch: main.
- Root Directory: backend; Dockerfile Path: ./Dockerfile; Docker Context: .
  Alternative with no Root Directory: Dockerfile backend/Dockerfile, context backend.
  Do not mix these two layouts.
- Use the Docker ENTRYPOINT. Leave Docker Command/start-command overrides empty.
- Before changing the current deployment branch, disable automatic deploys and
  inspect pending changes. Do not trigger a deployment merely to edit settings.
- Render supplies PORT (normally 10000). The file default resolves PORT, then
  SERVER_PORT, then local 8080. Spring environment binding treats SERVER_PORT as
  a higher-priority direct server.port override, so remove any stale SERVER_PORT
  setting in Render rather than assuming PORT overrides it. Spring Boot's default bind address accepts traffic on all interfaces;
  do not set SERVER_ADDRESS to localhost in Render. EXPOSE is metadata, not binding.
- Keep the database reachable from the service's region/network. Never start a
  PostgreSQL container or store database data in the application container.
- Budget database connections across service instances, migration operators and
  health probes; verify provider limits before changing Hikari pool sizing.
- Choose memory/CPU appropriate for the Java app; monitor startup and heap usage.
  No untested JVM memory limit is introduced here.

## Environment inventory (values must be supplied privately)

| Variable | Requirement |
| --- | --- |
| DB_URL | Required on Render. PostgreSQL JDBC URL (`jdbc:postgresql:` scheme), not an unconverted provider `postgres://` URL. Use provider-required TLS/certificate settings; avoid credentials in the URL. |
| POSTGRES_USER | Database login belonging to the selected DB_URL database. |
| POSTGRES_PASSWORD | Corresponding database password; runtime secret. |
| JWT_SECRET | Stable high-entropy signing secret; existing encoder requires at least 32 UTF-8 bytes. Do not regenerate per restart. |
| CORS_ALLOWED_ORIGINS | Comma-separated exact approved frontend origins. Include the actual Vercel Production/custom domain; add only explicitly approved preview/local origins. No paths, wildcards or trailing slash. |
| SMTP_HOST | Required because shared configuration includes the email profile. |
| SMTP_FROM | Required verified sender address. |
| SMTP_USERNAME, SMTP_PASSWORD | Required for authenticated Brevo SMTP; private runtime secrets. |
| PORT | Supplied by Render. No manual SERVER_PORT is needed in production. |

Optional SMTP settings already supported: SMTP_PORT (587), SMTP_AUTH (true),
SMTP_STARTTLS_ENABLED (true), SMTP_STARTTLS_REQUIRED (true), SMTP_SSL_ENABLED (false),
SMTP_CONNECTION_TIMEOUT_MS/SMTP_READ_TIMEOUT_MS/SMTP_WRITE_TIMEOUT_MS (5000).
Confirm the provider's transport combination; do not disable certificate checking.
Mail protocol debugging remains disabled. The .env.example comment describing
email as optional is outdated: current main includes the profile automatically.
No production .env is required or copied into the image. DB_URL is consumed by
spring.datasource.url, with POSTGRES_USER/PASSWORD supplying separate credentials.
Without DB_URL, the existing fallback is local Docker PostgreSQL; do not rely on
that fallback in Render. Do not configure TEST_DB_* or live-test flags in production.
Spring environment overrides can bypass file defaults: do not set Hibernate DDL
updates, Flyway clean, baseline-on-migrate or out-of-order migration overrides.

## Vercel CORS compatibility

The current Spring Security CorsFilter runs before JWT authentication. Exact
approved origins support GET/POST/PUT/PATCH/OPTIONS and Authorization, Content-Type,
Accept headers. Bearer tokens do not use credentialed cookie CORS. Login,
registration, Projects and Preferences browser requests use these supported methods.
The final production origin is not established in the repository: the operator
must confirm it in Vercel and configure CORS_ALLOWED_ORIGINS. A preview origin does
not cover production or other previews automatically. No all-vercel wildcard.

Known Auth-owned limitation: DELETE is absent from the CORS method allowlist, even
though Work Items has a DELETE link endpoint. Browser DELETE preflight will fail;
coordinate a separately reviewed Auth change if the frontend needs this operation.
No SecurityConfig or JWT changes are made by this deployment preparation.
Frontend production builds separately need WORKSYNC_API_BASE_URL pointing to the
approved backend API base ending in /api/v1/. Frontend source is unchanged.

After an approved deployment, verify an OPTIONS request to /api/v1/auth/login
with Origin set to the exact production origin, Access-Control-Request-Method POST
and Access-Control-Request-Headers content-type. Expect successful preflight and
the exact Access-Control-Allow-Origin. An unlisted origin must be rejected, and
an unauthenticated GET /api/v1/projects must still return 401. Do not log tokens.

## Health-check proposal — not implemented

No Actuator dependency or suitable public health controller exists. Protected URLs
return 401; login is POST-only and Swagger HTML is not a meaningful readiness check.
For the current code leave Render's HTTP health path unset, using its default TCP
check. TCP confirms listening, not ongoing database readiness.

Proposed next reviewed change: GET /healthz, anonymous GET only, returning a minimal
200 {"status":"UP"} after a short bounded database SELECT 1, or generic 503 when
unready. Expose no version, credentials, environment or exception details. Do not
probe SMTP or perform writes. This requires agreement with Auth for the exact
SecurityFilterChain GET matcher and tests; it is deliberately not introduced here.
Do not set /healthz as Render's health path before that implementation exists.

## Safe migration and rollout procedure

1. Inventory the deployed Flyway history and compare versions/checksums with the
   reviewed main artifact using an operator-controlled read-only connection.
   This preparation has not connected to production. Confirm the actual target DB,
   schema and outstanding migrations; never assume local and Render share data.
2. Obtain a verified provider backup/snapshot and prove its restore procedure.
   Rehearse migration and rollback on an isolated restored staging database.
   Existing versions are V1, V3–V11; V2 does not exist. V10 is Work Items history,
   V11 is personal preferences. No existing SQL migration is changed.
3. Review every pending migration for locks, runtime, existing-data constraints and
   compatibility with the old application during Render's instance replacement.
   Flyway's schema-history lock serializes migration execution, but does not make
   incompatible old/new application access safe. Use an approved maintenance window
   when compatibility cannot be demonstrated.
4. Use a least-privileged appropriate database role that can apply the required
   schema changes. Configure secrets privately. Keep ddl-auto=validate,
   flyway.clean-disabled=true and default outOfOrder=false. Do not repair history,
   baseline, delete history rows or rename previously applied migrations to force
   startup. Investigate any mismatch before proceeding.
5. After PR review/merge and operator approval, perform a controlled manual deploy
   of the selected main commit. Existing startup Flyway applies pending migrations
   before JPA validation/startup; no production migration was run by this task.
6. Inspect migration/startup logs privately, verify normal entry point and expected
   successful versions, CORS, authenticated role checks and database readiness.
   Confirm prior accounts, Projects, memberships and historical data remain intact.
7. If startup/migration fails, halt the rollout and investigate. Application rollback
   does not reverse database migrations; use a reviewed forward fix or coordinated
   restore strategy. Never invoke Flyway clean or ad-hoc destructive down scripts.

First-admin provisioning remains a separate explicit operator action documented in
first-admin-bootstrap.md. Do not run it during build/startup or this preparation.

## Local verification and limits

Run backend clean verify with TEST_DB_* pointing only to disposable PostgreSQL,
JWT_SECRET set to a generated test-only value and mocked JavaMailSender. Never load
production .env or execute manual SMTP tests. Build with:

```sh
docker build -t worksync-render-review:local backend
```

backend/.dockerignore excludes local environment files and generated build output.
The image's base tags are mutable; production digest pinning can be a later reviewed
supply-chain change. Changing artifact version requires keeping the Docker COPY
filename aligned. Confirm Render's outbound SMTP connectivity/plan/provider limits
with the operator; automated verification does not send a real email. Render Free
web services block outbound ports 25/465/587 and do not provide Render Shell.
The existing Brevo SMTP default (587) and Shell-based admin procedure therefore
need a suitable paid service plan or separately approved delivery/operator approach.
Render blocks outbound port 25 on all services. Free Render Postgres expires after
30 days and lacks backups; it is unsuitable for the production backup procedure.
See https://render.com/docs/free before selecting the production service/database plan.

Docker verification covers native Linux ARM64 and an explicit Linux AMD64 image
built and run under Docker Desktop emulation. The AMD64 image started on PORT=18765,
applied all ten V1/V3–V11 migrations on disposable PostgreSQL, returned protected
401 responses and allowed/unlisted preflight 200/403 responses. This verifies the
AMD64 build/runtime locally, not a live Render deployment. Emulated startup took
about 98 seconds; that is not a prediction of native Render startup time.

```sh
docker build --platform linux/amd64 -t worksync-render-review:amd64 backend
```

The first AMD64 cold build hit a Maven Plexus descriptor download failure. The
artifact was verified available (HTTP 200, valid POM), and the unchanged retry
built successfully. No dependency versions or business code were altered.

References: https://render.com/docs/web-services#port-binding,
https://render.com/docs/docker, https://render.com/docs/health-checks.


Verified locally on the preparation branch: 1,014 backend tests passed with zero
failures/errors/skips; all four environment-resolution cases passed. Maven verify
packaged the executable JAR. The reused Dockerfile built successfully and the image
started against disposable PostgreSQL on PORT=18765. JAR and image smoke tests
returned 401 for protected unauthenticated requests, 200 for an allowed-origin
preflight and 403 for an unlisted origin. The image contains Boot 4.1.2, normal app
entry point, PropertiesLauncher/bootstrap classes and all V1/V3–V11 migrations.
No bootstrap, production migration or real SMTP delivery was executed.
