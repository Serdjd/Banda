# Read the played instrument types without a session
Branch: `master`. Test runner: `bash /tmp/run-gradle-test.sh 'test --tests "<filter>"'` (Gradle 9.4.0 in a JDK 26 container; the host has JDK 21).

Objective: the registration page asks for the played instrument types before the visitor has an account, and the endpoint answers 401, so the list renders empty. Make that read public without exposing inactive entries and without opening anything else.

## Specs

### S1 — Anonymous read of the played instrument types
Acceptance: `GET /played-instrument-types` answers 200 to a request with no `Authorization` header, and the body is the same list an authenticated non-admin request got (which already excludes inactive entries: `CatalogManagementService.listPlayedInstrumentTypes()` defaults `includeInactive = false`).
Checks: an HTTP call with no token answers 200; a test covers it.

### S2 — Nothing else opens
Acceptance: the read is permitted for that one path and method only. Anonymous `GET /locations`, `GET /tags`, `GET /statuses`, `GET /played-instrument-types/{id}` and every write still answer 401/403 as today; `POST`/`PUT`/`DELETE` on the catalog keep `hasRole('ADMIN')`; the admin listing (`/admin/catalogs/played-instrument-types`) still includes inactive entries and stays ADMIN-only.
Checks: existing authorization tests stay green; a test asserts at least one sibling catalog read still refuses an anonymous request.

### S3 — The documented contract follows
Acceptance: `docs/api/auth-openapi.yaml` describes `GET /played-instrument-types` as a public operation, consistent with how the public `/auth/**` operations are described in that file (no 401/403 for it), and no other operation changes.
Checks: reading the file; the API document test, if it compares the generated document, still passes.

### S4 — Out of scope
The web keeps filtering active entries client-side; no other catalog gains public read access in this unit.

## Tasks
- T1 — S1, S2, S3 — delegated to gentle-ai-worker — `src/main/kotlin/com/treintaytres/auth/configs/SecurityConfiguration.kt` (permit the GET on that path), the authorization test, `docs/api/auth-openapi.yaml`. Risk: item 2 (authorization change on a public repository's API).

## Log
L1 — Web agent report (verbatim): «GET /played-instrument-types devuelve 401 "Authentication is required" sin token. La página de registro de la web lo lee SIN sesión ... Si el signup tiene que elegir tipos de instrumento, ese catálogo necesita lectura pública».
L2 — Owner-side decision taken while waiting: allow the anonymous read on the existing path instead of adding a `/public/...` alias, because the web already calls that path and a second path would duplicate the contract.
L3 — Evidence: `CatalogController.playedInstrumentTypes()` has no `@PreAuthorize`, and the service defaults to active entries only, so the only barrier is the filter chain's `anyRequest().authenticated()`.
L4 — Implementation evidence. `SecurityConfiguration.kt` permits only `GET /played-instrument-types`; the new DB-free slice test `CatalogReadAuthorizationFilterChainTest` boots the real filter chain: RED before the change (2 of 5 tests failed with 401 where 200 was expected), GREEN after (5/5), and the surrounding auth/inventory tests stay green (17 tests). `docs/api/auth-openapi.yaml` documents the GET as `security: []` with only its 200 response. Added afterwards by the parent, because the generated document still drifted from the checked-in one: `@SecurityRequirements` on `playedInstrumentTypes()` so springdoc emits `security: []` and the failure-response customizer stops adding 401/403/400/404, and the API description now names `GET /played-instrument-types` as public. Config and authorization tests pass (13s run in the JDK 26 container).
