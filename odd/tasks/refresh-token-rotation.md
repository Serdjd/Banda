# Refresh token rotation — identity without the security context
Branch: `fix/refresh-token-rotation`. Delivery: `ask-on-risk`. Test runner: `./gradlew test` (toolchain Java 26; local JDK is 21). The new coverage is unit and standalone MockMvc; `PruebasApplicationTests` still boots the full context against the configured dev database.

Objective: `POST /auth/refresh` must rotate the refresh token from the refresh token alone, without touching `SecurityContextHolder`, without double-hashing, and without silently returning a token that was never persisted.

## Specs

### S1 — Reported failure
User report, verbatim: «hay un problema en el refresh token, cuando llamo al endpoint con el token caducado, no es capaz de encontrar al current user y la función de extensión (currentUser) da un error class java.lang.String cannot be cast to class com.treintaytres.user.models.User».
Acceptance: `RefreshTokenService` and the refresh path no longer call `currentUser()`, so an anonymous principal (`String "anonymousUser"`) can never reach a `principal as User` cast.
Checks: the refresh path never reads `SecurityContextHolder`; a refresh call with an anonymous `SecurityContext` succeeds.

### S2 — Identity comes from the refresh token only
User decision, verbatim (option label + description): «Solo con el refresh token (recomendado) — El body queda { refreshToken } (o se ignora `token`). Se hashea lo recibido y se busca la fila + user en la DB. Es el patrón estándar: el access token vencido deja de importar y el CCE desaparece por diseño.» Preview, verbatim:
```
POST /auth/refresh
{ "refreshToken": "<raw>" }

→ hash(refreshToken) → SELECT user JOIN refresh_token
→ valida expiredAt → rota token → nuevo access + nuevo refresh
```
Acceptance: `RefreshTokenRequest` requires only `refreshToken` (`userAgent` and `ipAddress` optional, carried into the rotated row); `token` is no longer read. The user is resolved by `hash(refreshToken)` against `refresh_token.token`, joined to its `User`. An unknown token returns `401`, an expired token returns `401`.
Checks: request body without `token` returns `200` with a new access token and a new raw refresh token; unknown and expired refresh tokens return `401` and leave the stored row untouched.

### S3 — An expired access token must not abort the request
Climate of the report: «cuando llamo al endpoint con el token caducado».
Acceptance: `JwtAuthenticationFilter` continues the chain unauthenticated when the bearer token is expired (`ExpiredJwtException`), exactly as it already does when the header is absent. Protected paths keep rejecting the request through `anyRequest().authenticated()`; no protected resource becomes reachable with an expired token.
Checks: filter unit test asserts `filterChain.doFilter` runs and the context is cleared for an expired token, and that a non-expiry parsing error still goes to the exception resolver.

### S4 — Token format and rotation correctness
User decision, verbatim: «Flujo completo + tests (recomendado) — CCE, expiración del refresh token, hash crudo vs. hash guardado, rotación con verificación del UPDATE, y tests RED/GREEN del endpoint.»
Acceptance:
- `RefreshTokenService.createToken` stores `SHA-256(raw)` and returns **raw** to the client.
- `refresh` hashes the incoming raw value once and matches the stored hash; it never compares raw against stored hash and never hashes twice.
- `RefreshToken.expiredAt` is enforced before rotation.
- Rotation is scoped to the matched row (`id` + current hash) and its updated-row count is checked; `0` rows means the presented token is rejected, never a fresh token handed out.
Checks: RED/GREEN unit tests for `createToken` (stored hash ≠ returned value), `refresh` (rotated `newToken` = hash of the returned raw value; unknown, expired and non-updating rotations throw).
Out of scope: multi-device token families, revocation lists, reuse detection, `RefreshToken` schema changes (columns already exist; `ddl-auto: validate` stays satisfied), and `userAgent`/`ipAddress` capture at login/signup (still `""`).

### S5 — Rotation extends the session
User request, verbatim: «la sesión se tiene que extender al refrescar».
Acceptance: every successful rotation sets `refresh_token.expired_at` to `now + 30 days` (the window the entity and the column default already declare, in a single place), so a session used within the window never dies at the original 30-day mark. Nothing else about the row changes on rejection: a rejected refresh leaves `expired_at` untouched.
Checks: rotation passes `now + 30 days` (within a few seconds of it) to the UPDATE; a rejected refresh never calls the UPDATE.

### S6 — A bad request body answers 4xx, never 500
User request, verbatim: «lo del Post con body vacio ... me preocupa».
Acceptance: client input answers a 4xx, never `500`: an unreadable body answers `400`, a body sent with an unsupported content type answers `415`, and an `Accept` the API cannot satisfy answers `406` before the handler runs, so an unacceptable representation never rotates a token. An empty or unreadable body on `/auth/login` or `/auth/signup` answers `400`. On `POST /auth/refresh`, an empty body, `{}` or a blank `refreshToken` answers `401` (the request is understood, the credential is missing or invalid), and a malformed JSON body answers `400`.
Checks: `POST /auth/refresh` with no body, `{}` and a blank token all answer 401; a broken JSON body answers 400, an unsupported content type answers 415 and an unacceptable `Accept` answers 406 without calling the service, all through `GlobalExceptionHandler`; an empty body on login answers 400.

### S7 — Client-supplied metadata is validated before it reaches a column
User request, verbatim: «el ipAdrees me preocupa».
Acceptance: `refreshTokenRequest.ipAddress` is trimmed; blank means absent, so the values already stored on the row are kept; a non-blank value must be at most 45 characters (`refresh_token.ip_address` is `varchar(45)`), otherwise the request answers `400` instead of reaching the database. `userAgent` keeps its `Integer.MAX_VALUE` column and is only trimmed. Validation lives at the boundary, so `RefreshTokenService` never receives an out-of-range value from the HTTP entry point.
Checks: a 46-character `ipAddress` answers 400 and the service is never called; a valid `ipAddress` reaches the service trimmed; a blank one keeps the stored value on rotation.

## Tasks
- T1 — S3, S4 — inline — `JwtAuthenticationFilter` tolerates `ExpiredJwtException` + filter unit test. Commit 1 (`bed8e45`). Risk: item 3 (the filter runs on every request).
- T2 — S2, S4 — inline — `RefreshToken.isExpired`, `RefreshTokenRepository.findByTokenWithUser`/`rotate`, dead `updateRefreshToken` and `UserRepository.findByEmailAndRefreshToken` removed. Commit 2 (`8581749`).
- T3 — S1, S2, S4 — inline — `RefreshTokenService` (raw out, single hash, expiry, verified rotation, no `currentUser()`), `AuthenticationService.refresh(refreshToken, userAgent, ipAddress)`, `RefreshTokenRequest`, `AuthenticationController` 401 mapping. Commit 2 (`8581749`). Risk: item 2 (refresh-token handling), item 3 (request body and the value returned as the refresh token).
- T4 — S1-S4 — inline — RED/GREEN tests: `RefreshTokenServiceTest`, `AuthenticationControllerRefreshTest`, `JwtAuthenticationFilterTest`; `./gradlew test` 115/115. Commit 2 (`8581749`).
- T5 — S3, S4 — inline — verification round 1 found that the new expiry branch also wrapped `filterChain.doFilter`, so a downstream `ExpiredJwtException` re-dispatched the chain (double dispatch, resolver bypassed). Parsing and chain dispatch were split, `RefreshTokenRotationRegressionTest` and `JwtAuthenticationFilterDownstreamExpiryTest` added. Commit 3 (`b9550a6`). Risk: item 3.
- T6 — S5 — inline — rotation writes `now + 30 days` into `expired_at`, TTL declared once on `RefreshToken`. Risk: item 1 (the row's expiry is rewritten).
- T7 — S6 — inline — nullable `refreshToken` + optional body on `/auth/refresh` (missing credential → 401) and `HttpMessageNotReadableException` → 400 in `GlobalExceptionHandler`. Risk: item 3 (malformed-body status changes for every endpoint).
- T8 — S7 — inline — `ipAddress` trimmed and bounded to 45 characters at the controller boundary, violation → 400. Risk: item 1 (input reaching a stored column).

## Solution shape
Commit 1 and 2 are independent review slices (filter vs. refresh flow); commit 3 is the verification fix on top of commit 1's behaviour.

## Log
L1 — User request (verbatim): «hay un problema en el refresh token, cuando llamo al endpoint con el token caducado, no es capaz de encontrar al current user y la función de extensión (currentUser) da un error class java.lang.String cannot be cast to class com.treintaytres.user.models.User»
L2 — Exploration evidence: `/auth/**` is `permitAll` (`SecurityConfiguration.kt:31-33`), so `AnonymousAuthenticationFilter` installs a `String` principal; `RefreshTokenService.refresh` calls `currentUser()` only to build the `UPDATE` predicate (`RefreshTokenService.kt:52`, cast at `Extensions.kt:6`). Independent defects found: `createToken` returns the stored hash (`:37-42`), `findByEmailAndRefreshToken` compares the stored hash to the raw client value (`UserRepository.kt:14-15`), `refresh` hashes the incoming value a second time and ignores the update count (`:49-54`), `RefreshToken.expiredAt` is never read, and `JwtAuthenticationFilter` aborts the chain on `ExpiredJwtException` (`:42,55`).
L3 — User decisions (verbatim option labels): «Solo con el refresh token (recomendado)» and «Flujo completo + tests (recomendado)».
L4 — Verification round 1 (independent): S1, S2, S3, S4 met; baseline RED observed; 114 tests vs 102 at baseline. Findings acted on: the expiry branch swallowed downstream `ExpiredJwtException` and re-dispatched the chain (fixed in `b9550a6`, pinned by `JwtAuthenticationFilterDownstreamExpiryTest`). Findings left as advisories, not change-caused: `POST /auth/refresh` with an empty body still answers 500 (pre-existing), rotation never extends `expiredAt` (pre-existing, out of scope per S4), a client-supplied `ipAddress` longer than 45 characters would fail at the column, and an omitted `userAgent`/`ipAddress` overwrites the stored `""`.
L5 — Evidence recorded: `./gradlew test` green at 119 tests on the committed tree (baseline 102); 120 in the worktree, the extra one being the unrelated, untracked `GroupPersistenceModelTest`.
L6 — Verification round 2 (delta `b9550a6`): downstream non-expiry behaviour identical to base `a63263d` (one dispatch, one resolver call, nothing swallowed); the new guard fails only on `8581749`; expired token yields the same 403 as no token on `/users/me` and now reaches `/auth/refresh`. `JwtAuthenticationFilterDownstreamFailureTest` added to pin the pre-existing downstream contract.
L7 — User request (verbatim): «la sesión se tiene que extender al refrescar y lo del Post con body vacio y el ipAdrees me preocupa» — becomes S5, S6 and S7 with T6, T7 and T8.
L8 — Verification round 3 (delta `c8a385a`, S5-S7): no blockers, all three specs met, RED proven for the HTTP-level tests (500 before, 401/400 after). Advisories acted on: `HttpMediaTypeNotSupportedException` now answers 415 instead of 500, `TTL_DAYS`/`IP_ADDRESS_MAX_LENGTH` are the single source for the window, the column default, the `ip_address` width and the controller bound, and the product decision (30 days) is pinned by its own test. Advisories left open: real PostgreSQL execution of the rotate UPDATE (no isolated instance; the HQL and parameter binding are validated by the passing context load), and Tomcat-level oversized-body limits (MockMvc bypasses the container).
L9 — Verification round 4 (delta `5b447a1`): 406 mapping correct (only previously-500 requests changed, no 200 became 406), no branch shadowing in `GlobalExceptionHandler`, constant pins proven non-vacuous by mutation. Advisories acted on: the 406 case is now pinned (`AcceptNegotiationContractTest`), the login/signup empty-body check has a test (`AuthenticationControllerEmptyBodyTest`), and `POST /auth/refresh` declares `produces = application/json` so an unacceptable `Accept` is refused before the handler rotates the token (previously the client lost a rotated token it could not read). Left open and reported: real PostgreSQL execution of the rotate UPDATE, Tomcat-level body/negotiation limits, and the spec/DDL relationship for `refresh_token` (no migration file in the repo).
