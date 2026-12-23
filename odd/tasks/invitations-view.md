# Invitations view — list sent invitations and undo a mistaken one

Branch: `feat/invitations-view` (from `master` `0e04cc4`). Delivery: `ask-on-risk`. Test runner:
`./gradlew test` (toolchain Java 26; needs a reachable PostgreSQL plus
`SPRING_DATASOURCE_URL/USERNAME/PASSWORD` and a Base64 `SPRING_SECURITY_JWT_SECRET_KEY` of at least
64 bytes).

Objective: the band administrators need to see every sent invitation — pending, accepted, expired
or revoked — and undo an invitation sent by mistake. This is the backend half of T1 of
`vdc_react`'s `odd/tasks/invitations-view.md` (specs S1, S2); the dashboard view remains in that
repository.

## Specs

### S1 — `GET /invites` lists every sent invitation with its derived status
Acceptance: ADMIN and GROUP_LEADER only (`hasAnyRole('ADMIN', 'GROUP_LEADER')`, the same rule as
`POST /invite`). Answers `200` with `List<InvitationSummaryResponse>` ordered newest first
(`createdAt` descending, `id` descending on equal instants). Each item carries
`{ id, token, inviteeMail, groupId, groupName, createdBy, createdAt, expiresAt, acceptedAt, revokedAt, status }`;
`status` is derived with priority `ACCEPTED` (`used_at` present) > `REVOKED` (`revoked_at` present)
> `EXPIRED` (`expired_at` < now) > `PENDING`. Nullable legacy fields (`inviteeMail`, `groupId`,
`groupName`) stay nullable; `createdBy` is the creator's email like `InvitationResponse`.
Checks: `InvitationRevocationTest` (real service + database), `InvitationManagementEndpointTest`
(HTTP shape/order), `TokenRevocationGuardsTest` (query ordering).

### S2 — `DELETE /invites/{id}` undoes an invitation that was not accepted
Acceptance: ADMIN and GROUP_LEADER only. A pending or expired-but-unused invitation gets
`revoked_at` set and answers `200` with its `InvitationSummaryResponse` now `REVOKED`. An accepted
invitation (`used_at` present) answers `400` with a clear `detail` and the row is untouched; an
already revoked invitation answers `400` naming that; an unknown id answers `404`. A revoked token
is refused by `validateToken` (invalid-token path) and `consumeToken` (guarded update requires
`revoked_at IS NULL`), and `generateToken` no longer reuses it as the pending invitation for that
address, so inviting the same email again issues a fresh usable token. Migration V9 adds nullable
`token.revoked_at timestamp with time zone`; the `Token` entity maps `revokedAt: Instant?`.
Checks: `InvitationRevocationTest`, `InvitationManagementEndpointTest`,
`TokenRevocationGuardsTest`, `TokenRevocationMigrationTest`.

### S3 — Contract and documentation
Acceptance: `docs/api/auth-openapi.yaml` declares `GET /invites` (`listInvitations`) and
`DELETE /invites/{id}` (`revokeInvitation`), schema `InvitationSummaryResponse` with the status
enum, and the 200/400/401/403/404 responses mirroring the existing injected contract.
Checks: manual contract edit matching the controller operations.

## Tasks
- T1 — S1, S2, S3 — worker — `Token.kt`, `TokenService.kt`, `TokenRepository.kt`,
  `InvitationController.kt`, new `InvitationSummaryResponse.kt` / `InvitationStatus.kt`,
  migration `V9__token_revocation.sql`, `docs/api/auth-openapi.yaml`, tests under
  `src/test/kotlin/com/treintaytres/auth` (`InvitationRevocationTest`,
  `InvitationManagementEndpointTest`, `TokenRevocationGuardsTest`,
  `TokenRevocationMigrationTest`). Risk: Flyway migration (new nullable column) and authorization
  on two new routes.

## Log
L1 — Owner request (verbatim): «Añade una vista para poder ver las invitaciones enviadas, ver
cuales están pendientes, aceptadas y poder deshacer la invitación por si se equivocan».

L2 — Evidence before the change: `token` held `invitee_email`, `group_id`, `created_by`,
`created_at`, `expired_at`, `used_at`; there was no revocation column, no listing endpoint and no
undo endpoint (`InvitationController` only had `POST /invite`). `TokenService.validateToken`
checked expiry and consumption and `findLiveInvitationsByEmail` selected `used_at IS NULL`. The
last Flyway migration was V8.

L3 — Implementation evidence. Migration V9 adds nullable `revoked_at timestamp with time zone`;
`Token.revokedAt`, `TokenRepository` guards/list query, `TokenService.listInvitations` /
`revokeInvitation`, `InvitationController.listInvitations` / `revokeInvitation` (`GET /invites`,
`DELETE /invites/{id}`) and `InvitationSummaryResponse` / `InvitationStatus` were added. RED
before implementation: `./gradlew --no-daemon compileTestKotlin` failed naming the absent API
(`Unresolved reference 'InvitationStatus'`, `'InvitationSummaryResponse'`, `'listInvitations'`,
`'revokeInvitation'`, `'revokedAt'`). After implementation the focused run of the four new test
classes plus `TokenServiceTest` passed: 38 tests, 0 failures. Full suite `./gradlew --no-daemon test`
against a throwaway PostgreSQL 17 container `banda-test-db` (database `banda_test`, one `"group"`
row id 1 seeded only there, reached through a single SSH tunnel to an in-container TCP proxy): 517
tests, 0 failures, 0 errors, 0 skipped across 112 classes (493 baseline plus 24 new). No production
`banda` database and no existing `banda-db` container was touched; the throwaway container, proxy
and tunnel were removed after the run.
