# Self-service played instruments for the member's own profile
Branch: `feat/me-played-instruments`. Delivery: `ask-on-risk`. Test runner: `./gradlew test` (toolchain Java 26; needs a reachable PostgreSQL plus `SPRING_DATASOURCE_URL/USERNAME/PASSWORD` and a Base64 `SPRING_SECURITY_JWT_SECRET_KEY` of at least 64 bytes).

Objective: let a member state the whole set of instruments they play from their own profile — several instruments, one of them primary — without passing through the admin-only `PUT /people/{id}` route, and without ever leaving the stored primary pointing at an instrument the stored set no longer contains. Scope is one self-service endpoint plus its documentation; the admin route and the primary-only route keep their current behaviour.

## Specs

### S1 — `PUT /members/me/played-instruments` names the whole set and its primary
Acceptance: the route lives in `MemberProfileController` as `setOwnPlayedInstruments`, so springdoc derives `operationId: setOwnPlayedInstruments` under tag `member-profile-controller`. It carries no `@PreAuthorize`: like the sibling `/members/me` routes the rule is "the authenticated caller", decided in the service where the caller is resolved. The body is `PlayedInstrumentsRequest(playedInstrumentTypeIds: List<Long>? = null, primaryPlayedInstrumentTypeId: Long? = null)` beside `PrimaryInstrumentRequest` in `src/main/kotlin/com/treintaytres/user/dtos/MemberProfileResponse.kt`. The answer is 200 with the same `MemberProfileResponse` shape the read routes use — instruments sorted by name, each with `primary` — computed from what was stored, not from what was requested.
Checks: `MemberPlayedInstrumentsEndpointsTest` asserts the response body and that the stored join rows and `person.primary_played_instrument_type_id` match.

### S2 — Validation and the primary rule run before anything is written
Acceptance: every rule is checked before `person.playedInstrumentTypes` or `person.primaryPlayedInstrumentType` is assigned, so a refused request leaves the stored rows and the stored primary untouched. `playedInstrumentTypeIds` is required and non-empty after deduplication; empty or absent answers 400 (`InvalidRequestException`, detail `The request must name at least one played instrument type`). Every id must exist and be active in `played_instrument_type`, loaded through `PlayedInstrumentTypeRepository`; any id that does not answers 400 naming the offending ids ascending, comma-separated (`Played instrument types do not exist or are not active: <ids>`). An explicit `primaryPlayedInstrumentTypeId` must be one of the requested ids, else 400 (`Instrument <id> is not one of the requested instruments, so it cannot be their primary instrument`). When it is absent the member's current primary is kept if it is still in the new set, and otherwise the lowest id of the new set takes over (`minByOrNull { it.id }`, the rule `V5` used for its backfill). A non-empty set therefore always ends with a primary, never NULL. The accepted write replaces `person.playedInstrumentTypes` with the loaded types, sets `person.primaryPlayedInstrumentType` and flushes through `personRepository.saveAndFlush`.
Checks: one test per rule asserts the exact 400 body and that the join rows and the primary column are unchanged; the keep and lowest-id cases assert the stored primary.

### S3 — The member is the authenticated caller, never an id in the path
Acceptance: the member is resolved as `currentUser().personOrNull()?.id`; a caller with no linked person answers 404 with detail `The authenticated user has no member profile, so there is no set of played instruments to update` and the same problem-detail title and description the sibling `/members/me` routes answer. There is no route to write somebody else's set: an administrator edits a person through `PUT /people/{id}`, which is unchanged.
Checks: the no-profile case asserts status, title, description and detail against the sibling profile read.

### S4 — The existing primary-instrument route is untouched
Acceptance: `PUT /members/me/primary-instrument`, `setOwnPrimaryInstrument`, `PrimaryInstrumentRequest` and the profile read keep their current behaviour, including accepting `null` to clear the primary.
Checks: the pre-existing `MemberPrimaryInstrumentEndpointsTest` passes unchanged.

### S5 — The documented contract and this record follow
Acceptance: `docs/api/auth-openapi.yaml` gains the `PUT /members/me/played-instruments` path (operationId `setOwnPlayedInstruments`, request body `PlayedInstrumentsRequest` with both fields, 200 `MemberProfileResponse`, 400/401/403/404 `ProblemDetail`) and the `PlayedInstrumentsRequest` schema, mirroring the primary-instrument entry without reordering unrelated content.
Checks: reading the file; no test compares the checked-in document, so this is a structural check.

### S6 — Out of scope
- Clearing the primary to NULL is not offered by this route: a non-empty set always names a primary, and the primary-instrument route keeps its own "clear to NULL" behaviour.
- No change to registration or to deactivation of a played instrument type; both keep the rules `attendance-and-profiles` gave them.
- No UI work in this repository.

## Tasks
- T1 — S1, S2, S3, S4 — delegated to gentle-ai-worker — `MemberProfileController.kt`, `MemberProfileService.kt`, `MemberProfileResponse.kt` and the new `MemberPlayedInstrumentsEndpointsTest.kt`. Risk: item 1 (a member can rewrite the set their own primary points into).
- T2 — S5 — same slice — `docs/api/auth-openapi.yaml` and this file.

## Log
L1 — Owner request (verbatim): «se te ha olvidado en el perfil que una persona, tiene que tener un instrumento principal, pero puede tocar más de un instrumento.» Backend facts at the start of the slice: `person_played_instrument_type` holds the many-to-many set and `person.primary_played_instrument_type_id` (`V5__primary_instrument.sql`) holds the single primary, backfilled to each member's lowest played instrument id; a member's set could only be replaced through `PUT /people/{id}` (ADMIN/GROUP_LEADER), and `PUT /members/me/primary-instrument` (S10 of `attendance-and-profiles`) only chooses among the instruments already stored and accepts `null` to clear it. The profile already answers `playedInstruments` as `{id, name, primary}` sorted by name, so the gap was the self-service write, not the read.

L2 — Verification evidence. RED observed before the implementation: `MemberPlayedInstrumentsEndpointsTest` (7 tests) ran against a throwaway PostgreSQL 17 on a loopback-only port of the LAN host, and all seven failed at the status assertion — the unmapped path answered 500 from the advice's catch-all — so the tests fail for the missing route and not for the fixture. GREEN after implementing the route, the DTO and the service method: same class, 7 tests, 0 failures. Full suite: `./gradlew --no-daemon test`, 439 tests, 0 failures, 0 errors, 0 skipped across 100 classes, including the unchanged `MemberPrimaryInstrumentEndpointsTest`. Two tests of `AuthTokenExpiryUnitTest` failed on the first full run of the empty throwaway database: its fixture inserts a person with `group_id = 1` and no group row, so it assumes the populated database this project normally runs tests against (`person_group__fk` violation); seeding a `"group"` row with id 1 in the throwaway database — never in the tracked tree — made them pass, and the suite was green. No production database and no existing `banda-db` container was touched: the throwaway container and its tunnel were removed after the run.
