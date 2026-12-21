# Invitations ask only for the email; the signup asks for the section

Branch: `feat/invite-email-only` (from `master` `e98480d`). Delivery: `ask-on-risk`. Test runner:
`./gradlew test` (toolchain Java 26; needs a reachable PostgreSQL plus
`SPRING_DATASOURCE_URL/USERNAME/PASSWORD` and a Base64 `SPRING_SECURITY_JWT_SECRET_KEY` of at least
64 bytes).

Objective: the invite form asked for the section of the invitee, which is meaningless when the
person already has a member record with a section (registration links by phone and keeps it). The
invitation now asks only for the email; a person who is not in the band yet states their section
during signup, from the public catalogue of active sections. This is the backend half of T1 of
`vdc_react`'s `odd/tasks/invite-email-only.md` (specs S1, S2, S3); the frontend half remains in that
repository.

## Specs

### S1 — `POST /invite` asks only for the email
Acceptance: `InvitationRequest.groupId` is optional (`Long? = null`). An invitation issued without
a section is stored with a null `token.group_id` and answered with `groupId: null`. When a section
is given, today's validation stays: unknown section answers 404, inactive answers 400. The advisory
lock on the lowercased address and the "address already has an account" refusal stay.
Pending-invitation rules: the same email twice returns the existing pending invitation, field by
field. A pending invitation stays the only one the address has: a request without a section answers
the pending invitation whatever section it carries, and a pending invitation without a section
serves a request that names one; only two named sections that disagree are refused, naming the
pending section. `TokenService.validateToken` accepts an email-only invitation (a missing group no
longer invalidates it); the email template and email flow are unchanged.
Checks: `InviteWithoutSectionTest` (service against the database), `InvitationEndpointHttpTest` and
`InvitationMailFailureTest` (HTTP/controller), `TokenServiceTest` (unit).

### S2 — `POST /auth/signup` accepts an optional section
Acceptance: `RegisterUserRequest` gains `groupId: Long? = null`. In `AuthenticationService.signUp`
the invitation's group may be null (the active check runs only when the invitation names one).
`resolvePerson` keeps its phone-digit lookup untouched: a person found by phone is linked and keeps
its own section — any `groupId` from the invitation or the signup is ignored and never overwrites
it. When no person exists, the group is the invitation's group if present, otherwise the signup's
`groupId`; the chosen group is validated to exist and be active, and missing/unknown/inactive
answers 400 (`InvalidRequestException`) with a `detail` naming the case.
Checks: `SignUpSectionChoiceTest` (`@SpringBootTest @Transactional`, real controller + token
validation + advice) asserts the stored `person.group_id` for each case and that a refused signup
creates no member/account and leaves the invitation unused; `AuthenticationServiceTest` keeps its
mock-based cases green.

### S3 — `GET /groups` is readable without a session
Acceptance: `SecurityConfiguration` permits `GET /groups` for anonymous requests only; `GET
/admin/groups` and every write (`POST/PUT/DELETE /groups…`) keep their authentication and
`hasRole('ADMIN')` rules. `GET /groups` already answers active sections only
(`GroupManagementService.listGroups()` defaults `includeInactive = false`). `GroupController.groups()`
carries `@SecurityRequirements` so the generated document mirrors the public read.
Checks: `GroupReadAuthorizationFilterChainTest` boots the real filter chain and asserts anonymous
`GET /groups` answers 200 with the active list, `GET /admin/groups` still answers 401 anonymous and
403 to a musician, and the writes still require a session and an admin.

### S4 — Documented contract and out of scope
Acceptance: `docs/api/auth-openapi.yaml` marks `GET /groups` as public (`security: []`, no failure
contract), makes `InvitationRequest.groupId` and `InvitationResponse.groupId` nullable,
`InvitationRequest.groupId` not required, and adds the nullable `RegisterUserRequest.groupId`.
No Flyway migration is needed: `token.group_id` is already nullable in `V1__baseline.sql`
(`group_id bigint`, line 291) and in the legacy `database/migrations/legacy/001_invitation_group_binding.sql`
(`ADD COLUMN IF NOT EXISTS group_id BIGINT`), and the `Token` entity already maps
`var group: Group? = null`. Out of scope: the `vdc_react` invite panel and signup wizard (T2 of the
frontend task), invitation email content, and any other endpoint.

## Tasks
- T1 — S1, S2, S3 — worker — `src/main/kotlin/com/treintaytres/auth` (`InvitationRequest`,
  `RegisterUserRequest`, `InvitationResponse`, `TokenService`, `AuthenticationService`,
  `SecurityConfiguration`, `OpenApiConfiguration`, `InvitationController` docs),
  `src/main/kotlin/com/treintaytres/user/controllers/GroupController.kt`,
  `docs/api/auth-openapi.yaml`, tests under `src/test/kotlin/com/treintaytres`
  (`InviteWithoutSectionTest`, `SignUpSectionChoiceTest`, `GroupReadAuthorizationFilterChainTest`,
  plus `TokenServiceTest`, `AuthenticationServiceTest`, `RefreshTokenRotationRegressionTest`,
  `InvitationMailFailureTest`, `InvitationEndpointHttpTest`). Risk: authorization change
  (`GET /groups` public) and nullable response field `InvitationResponse.groupId`.

## Log
L1 — Owner request (verbatim): «no tiene ningún sentido q para invitar a alguien te pida el grupo
al que pertenece. Porque puede ser ya una persona creada con grupo asignado previamente.»

L2 — Owner decision: «El registro pide la sección» — the invitation carries only the email; if the
person already exists by phone they keep their section; if they are new, the registration step asks
for the section from the public catalogue of active sections.

L3 — Evidence at the start of the slice: `InvitationRequest {inviteeMail, groupId}` required a
group and `TokenService.generateToken(groupId: Long, …)` used it for the token;
`AuthenticationService.signUp` rejected invitations without a group and used `invitation.group`
when creating a new person; `RegisterUserRequest` had no `groupId`; `GET /groups` required a session
(only `GET /played-instrument-types` and `/auth/**` were open). `token.group_id` is nullable in the
schema (`V1__baseline.sql:291`, legacy `001_invitation_group_binding.sql`), so no Flyway migration
is added.

L4 — Implementation evidence. RED before the change: `./gradlew --no-daemon compileTestKotlin`
failed naming the absent rules — `Null cannot be a value of a non-null type 'Long'` for
`generateToken(null, …)` in `InviteWithoutSectionTest` and `TokenServiceTest`, `No value passed for
parameter 'groupId'` for `InvitationRequest("invitee@example.test")` in
`InvitationMailFailureTest`, and `Too many arguments` for the `AuthenticationService` constructions
that now take `GroupRepository`. GREEN after implementing `TokenService` (optional group, pending
reuse, email-only token valid, nullable `InvitationResponse.groupId`), `AuthenticationService`
(optional invitation group, `chosenGroup` from the signup when no member exists, existing member's
section untouched), `SecurityConfiguration` (`GET /groups` permitAll), `GroupController`
(`@SecurityRequirements` on the public read) and the DTOs: the focused run of the invitation,
signup, token, group and OpenAPI tests passed with 0 failures. Full suite `./gradlew --no-daemon
test` against a fresh throwaway PostgreSQL 17 container `banda-test-db` (database `banda_test`, one
`"group"` row id 1 seeded only in that throwaway database, reached through a single SSH tunnel to
an in-container TCP proxy): 493 tests, 0 failures, 0 errors, 0 skipped across 108 classes (473
baseline plus 20 new: `InviteWithoutSectionTest` 5, `SignUpSectionChoiceTest` 7,
`GroupReadAuthorizationFilterChainTest` 5, and 3 added to existing classes). No production `banda`
database and no existing `banda-db` container was touched; the throwaway container, proxy and
tunnel were removed after the run. No Flyway migration was needed; `docs/api/auth-openapi.yaml`
mirrors the nullable `groupId` fields and the public `GET /groups`.
