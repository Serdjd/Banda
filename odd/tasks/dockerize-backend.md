# Dockerize the backend
Branch: `master` (user asked for the work to land on master). Test runner: `docker compose` against a real Postgres, plus HTTP probes.

Objective: package the Spring Boot backend as a container image and a compose stack (API plus Postgres), prove the stack runs, then push the change to master and remove the container runtime installed to test it.

## Specs

### S1 — Work on master
Acceptance: the working tree is on `master`, fast-forwarded to `origin/master`, before any file is added.
Checks: `git status -sb` reports `## master...origin/master` with no divergence.

### S2 — `Dockerfile` builds a runnable image of the backend
Acceptance: multi-stage image; the build stage compiles with the project's Java 26 toolchain through the Gradle wrapper (`bootJar`, tests excluded from the image build); the runtime stage ships only the executable jar, installs `curl` for the healthcheck, runs as a non-root user, sets `APP_STORAGE_IMAGES_ROOT=/app/data/images`, and exposes 8080.
Checks: `docker build` succeeds; `docker image inspect` shows the non-root user and the 8080 exposure; the container starts and serves HTTP.

### S3 — `docker-compose.yml` runs API plus PostgreSQL
Acceptance: two services (`api`, `db`); Postgres data on the named volume `db-data`; member photos on the named volume `images` mounted at `/app/data/images`; the API waits for the database healthcheck before starting; the datasource is overridden through `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD`, with `POSTGRES_*` defaults so the stack runs with no extra file; the API healthcheck reads the public `/v3/api-docs` endpoint as a readiness probe.
Checks: `docker compose config` validates; `docker compose up -d` reaches `healthy` for both services with no extra configuration.

### S4 — The stack is proven working
Acceptance, observed against the running compose stack: both services report `healthy`; the API answers `200` on `/v3/api-docs` (which only responds once Flyway and Hibernate validation succeeded); `flyway_schema_history` reports the bundled migrations applied; a public endpoint answers with its documented contract (bad login credentials are rejected, not a 5xx); the `images` volume is writable by the runtime user.
Checks: `docker compose ps`, HTTP calls with `curl`, and SQL queries through `docker compose exec db psql`.

### S5 — Landed on master
Acceptance: one commit on `master` holding `Dockerfile`, `.dockerignore`, `docker-compose.yml` and the `application.yml` comment that claimed the repository had no container files; pushed to `origin/master` only after S4 passed.
Checks: `git log --stat -1`, `git push`, then `git status -sb` showing no divergence.

### S6 — Container runtime removed afterwards
User decision: Colima and the Docker CLI are installed only to prove S4, and are uninstalled afterwards, including their state and the volumes created for the test.
Checks: `colima delete --force`, `brew uninstall colima docker docker-compose`, then no `docker`/`colima` binary on PATH and no leftover Colima VM, `~/.colima`, `~/.docker` state created by this session, or test volumes.

## Tasks
- T1 — S1 — inline — checkout `master` and fast-forward to `origin/master`. Risk: none. Done: `master` at `5578210`, equal to `origin/master`.
- T2 — S2, S3 — inline — commit `6f69a60`; `Dockerfile`, `.dockerignore`, `docker-compose.yml`, `src/main/resources/application.yml` (comment only), `src/main/kotlin/com/treintaytres/shared/service/ImageStorageService.kt` (comment only), `.gitignore` + `gradle/dist/.gitkeep` for the optional local Gradle mirror. Risk: item 5 (new container packaging is a delivery path the project did not have).
- T3 — S4 — inline — commit `6f69a60`; image built (`banda-api:latest`, 21 steps), stack up, probes run; independent `gentle-ai-verify` returned PASS on S1–S4. Risk: item 5.
- T4 — S5 — inline — commit `6f69a60` on `master`, pushed to `origin/master` (`5578210..6f69a60`). Risk: item 5 (publishing the new delivery files).
- T5 — S6 — inline — uninstall Colima, Docker CLI and compose, delete the Colima VM and the test volumes. Risk: item 5 (removing installed tooling and local container state).

## Log
L1 — User request (verbatim): «cambia a la rama master, dockeriza el back  creando dockerfile y compose y cuando pruebes que funciona, subelo a master»
L2 — User decision (verbatim) when asked how to proceed without a container runtime: «Usa colima, pero luego desintalaló todo»
L3 — Evidence: no container runtime was installed on the machine (`docker`, `podman`, `colima`, `docker-compose` all absent from PATH; no Docker Desktop in `/Applications`), so S4 requires installing one, and S6 records the user's commitment to uninstall it.
L4 — Evidence, build and runtime. This network throttles GitHub release assets to ~85 KB/s per connection, so the Colima VM image (colima-core v0.10.4, sha512 verified) and the Gradle 9.4.0 distribution (sha256 verified against services.gradle.org) were fetched over parallel ranges; the wrapper aborts its own download with `timeout (10000ms)`. The Dockerfile therefore accepts a git-ignored `gradle/dist/gradle-9.4.0-bin.zip` (same pinned version) and falls back to the wrapper when it is absent. Observed: `docker-compose ps` healthy for `banda-api-1` and `banda-db-1`; `/v3/api-docs` 200 (89,109 bytes); `flyway_schema_history` 8 rows, all `success`, max version 8; `POST /auth/login` with wrong password 401 `Bad credentials`; `GET /users/me` without token 401 `Authentication is required`; container runs as `uid=999(app)`; `/app/data/images` owned by `app` and writable; volumes `banda_images` and `banda_db-data` mounted `rw`.
L5 — Verifier findings, and what was done with each: (a) the Postgres port was published on all interfaces — fixed, the mapping is now `127.0.0.1:${POSTGRES_PORT:-5432}:5432` and re-verified; (b) hardcoded JWT, SMTP and datasource secrets in `application.yml` are pre-existing and now also ship inside `/app/app.jar` — reported, not changed here because it needs the owner to rotate the leaked secrets; (c) the local-mirror branch runs the extracted Gradle 9.4.0 directly instead of `gradlew` — accepted, same pinned distribution, wrapper stays the default path; (d) the `/v3/api-docs` healthcheck is readiness-only — accepted, it is what S3 asks for.
