# Externalize the secrets committed in application.yml
Branch: `master`. Test runner: the compose stack plus a JDK 26 container for Gradle (the local JDK is 21).

Objective: remove every real credential from the tracked configuration so the application reads them from the environment, and prove the stack still runs when they are provided and refuses to start when they are missing.

## Specs

### S1 — No real credential left in tracked files
Acceptance: `src/main/resources/application.yml` carries no JWT signing secret, no SMTP username or password, and no database host/user/password of the real server. A repo-wide search for the four leaked literals (`a6e4baa6c8b6f862…`, `dOpP841QT…`, `7e602e001@smtp-brevo…`, `192.168.0.253`) over tracked files returns nothing outside the ODD records that quote this work.
Checks: `git grep` over the tracked tree for each literal; the only matches allowed are inside `odd/tasks/credentials-externalization.md` when quoting the decision.

### S2 — Secrets come from the environment; startup fails fast when a required one is absent
Acceptance:
- `spring.security.jwt.secret-key: ${SPRING_SECURITY_JWT_SECRET_KEY}` — no default.
- `spring.datasource.url`, `username`, `password` come from `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` — no defaults.
- `spring.mail.username` and `spring.mail.password` come from `SPRING_MAIL_USERNAME` and `SPRING_MAIL_PASSWORD` with an empty default: mail is not needed for the application to start, and an empty value is not a credential.
- Every non-secret setting keeps its current value: JWT expiration time, Flyway settings, JPA settings, mail host/port/from/properties, `spring.app.*`, and the storage root `${APP_STORAGE_IMAGES_ROOT:./data/images}`.
Checks: starting the `api` container without `SPRING_SECURITY_JWT_SECRET_KEY` exits non-zero and the log names the unresolved `spring.security.jwt.secret-key`; with the variables provided the application starts.

### S3 — The compose file carries no secret of its own
Acceptance: the `api` service forwards `SPRING_SECURITY_JWT_SECRET_KEY`, `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `SPRING_MAIL_USERNAME` and `SPRING_MAIL_PASSWORD` from the operator's environment. The throwaway Postgres of the stack keeps its local `banda` credentials as compose defaults (they only exist inside the compose network and are not a real credential); nothing else is committed.
Checks: `docker-compose config` validates; the committed compose file contains no JWT secret and no real SMTP or database credential.

### S4 — The dockerized stack is proven again with the new wiring
Acceptance, observed against the running stack: both services `healthy`; `GET /v3/api-docs` 200; `POST /auth/login` with wrong credentials 401; `flyway_schema_history` still holds 8 successful migrations.
Checks: `docker-compose ps`, `curl`, and the `flyway_schema_history` query run through the already-verified stack recipe.

### S5 — Docs state what the operator must provide
Acceptance: the compose comments and this document list the six environment variables, say which are required to start, and warn that `./gradlew test` needs the same variables because the integration tests boot the real context.
Checks: reading the files.

### S6 — Out of scope, by the owner's decision
- The leaked values stay in the public git history: the owner chose not to rewrite history.
- Rotation of the Brevo SMTP key, the database password and the JWT signing secret is the owner's job; this work generates no secret and reads none.

## Tasks
- T1 — S1, S2, S5 — inline, delegated to gentle-ai-worker — `src/main/resources/application.yml`, this document. Risk: item 2 (credentials and authentication configuration).
- T2 — S3 — inline, delegated to gentle-ai-worker — `docker-compose.yml` env forwarding. Risk: item 2, item 5 (the stack's delivery contract changes: it no longer starts with zero configuration).
- T3 — S4 — inline — rebuild the image (the previous one embedded the secrets in the jar), restart `api` with the variables, probe the healthy path and the failure path without the JWT secret. Risk: item 2. Done; evidence in L7.

## Log
L1 — User request (verbatim): «vamos primero con todo lo que has filtrado»
L2 — Evidence: the repository `Serdjd/Banda` is public, and the JWT signing secret, the Brevo SMTP credentials and the database password sit in `src/main/resources/application.yml` in the current tree and in the public history.
L3 — User decisions (verbatim option labels): «Externalizo y vos rotás todo» and «No reescribir historial». This work therefore externalizes the values and generates no secret; the owner rotates the SMTP key, the database password and the JWT secret outside the repository.

L4 — T1 + T2 implemented (S1, S2, S3, S5). `src/main/resources/application.yml` now reads `spring.security.jwt.secret-key: ${SPRING_SECURITY_JWT_SECRET_KEY}`, `spring.datasource.url`/`username`/`password` from `SPRING_DATASOURCE_URL`/`SPRING_DATASOURCE_USERNAME`/`SPRING_DATASOURCE_PASSWORD` (no defaults), and `spring.mail.username`/`password` from `SPRING_MAIL_USERNAME`/`SPRING_MAIL_PASSWORD` (empty default). Every other setting keeps its value: JWT `expiration-time: 3600000`, Flyway, JPA, `spring.mail.from`/`host`/`port`/`properties`, `spring.app.*`, and `spring.app.storage.images-root: ${APP_STORAGE_IMAGES_ROOT:./data/images}`. `docker-compose.yml` forwards the same six variables to the `api` service from the operator environment and commits no JWT secret and no real SMTP or database credential; the throwaway Postgres of the stack keeps its local `banda` defaults and the datasource defaults in `api` point at that `db` service.

L5 — Operator contract (S5), repeated in the `docker-compose.yml` comments. The six variables are `SPRING_SECURITY_JWT_SECRET_KEY`, `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`. Required to start: `SPRING_SECURITY_JWT_SECRET_KEY` (no default, the application fails fast on the unresolved `spring.security.jwt.secret-key`). `SPRING_DATASOURCE_URL`/`USERNAME`/`PASSWORD` default in compose to the throwaway `db` service (`jdbc:postgresql://db:5432/banda`, `banda`, `banda`) but have no default in `application.yml`, so any non-compose launch must provide them. `SPRING_MAIL_USERNAME` and `SPRING_MAIL_PASSWORD` are optional: they default to empty, which is not a credential and leaves the application startable without mail. Warning: `./gradlew test` on the host needs the same variables, because the integration tests boot the real application context.

L6 — Verification evidence for T1/T2 (no Docker daemon used, per the T3 split): `git grep -n -F` for each of the four literals over the tracked tree; `ruby -ryaml -e 'YAML.load_file("docker-compose.yml")'` parses; `git grep -n -F` inside `docker-compose.yml` for the four literals returns nothing. Residual, out of this task's edit surfaces: the host literal `192.168.0.253` still appears in `database/seeds/README.md`, `odd/tasks/attendance-and-profiles.md`, `odd/tasks/qa-defects.md` and `odd/tasks/rehearsal-api-contract.md`; the parent decides whether S1 covers them.
L7 — Evidence, T3/S4 against the rebuilt image. `git grep` over the tracked tree finds none of the four literals outside L3 and this record; `docker-compose config --quiet` passes; the `application.yml` extracted from `/app/app.jar` in the image carries only the six placeholders and no credential. Failure path: `docker run` of the image with the datasource variables and no `SPRING_SECURITY_JWT_SECRET_KEY` exits 1 with `PlaceholderResolutionException: Could not resolve placeholder 'SPRING_SECURITY_JWT_SECRET_KEY'`. Healthy path: `docker-compose up -d` with a throwaway random value for the variable leaves `banda-api-1` and `banda-db-1` healthy, `/v3/api-docs` 200, `POST /auth/login` wrong password 401, and `flyway_schema_history` 8 rows with max version 8. Left as residual risk and reported: the host address `192.168.0.253` (no credentials) remains in three historical ODD records (`odd/tasks/attendance-and-profiles.md`, `qa-defects.md`, `rehearsal-api-contract.md`); `database/seeds/README.md` was sanitized to read `DB_URL`, `DB_USER` and `DB_PASSWORD` from the environment.
L8 — Verifier findings and the fixes. F1 (blocker): compose passed an empty string for the unset `SPRING_SECURITY_JWT_SECRET_KEY`, and the application only noticed when the first token was needed (500 `WeakKeyException` while the container reported healthy). Fixed in two places: the compose file keeps a plain `${SPRING_SECURITY_JWT_SECRET_KEY}` (a `:?` would abort every compose command, including `build` and `ps`, without the runtime secret) and `JwtServiceImpl` now builds the signing key when the service is constructed, so a blank, non-Base64 or sub-256-bit key stops startup naming `spring.security.jwt.secret-key`. Test-first: `JwtServiceSecretValidationTest` (empty key rejected, 128-bit key rejected, 256-bit key accepted) failed before the change and passes after it in a JDK 26 container together with `TokenServiceTest`. Re-verified on the rebuilt image (`sha256:996c5f02…`): empty key exits 1 with `secret-key must decode to at least 32 bytes … decodes to 0 bytes`; a 128-bit key exits 1 with `… decodes to 16 bytes`; with a throwaway 48-byte Base64 key both services are healthy, `/v3/api-docs` 200, `POST /auth/login` wrong password 401, `flyway_schema_history` 8 rows at version 8. F2: the SMTP password and username quoted in L3 are truncated to `dOpP841QT…` and `7e602e001@smtp-brevo…`. F3: the host address stays in the three historical records, without credentials; reported, not rewritten. Observed while probing and NOT part of this unit: a malformed `Authorization: Bearer` value answers 500 `Unexpected server error` (the filter forwards the jjwt parse failure to the generic handler) instead of 401; pre-existing, tracked for its own unit.
