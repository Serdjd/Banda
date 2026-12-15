# Harden the signing key check and the password input
Branch: `master`. Test runner: `./gradlew --no-daemon test --tests "<filter>"` (JDK 26 is installed on the host and the wrapper distribution 9.4.0 is cached).

Objective: stop accepting a signing key that jjwt rejects at the first login, and give the password fields a declared size so an out-of-range value is a 400 instead of a server error.

## Specs

### S1 — The signing key check matches the signature algorithm
Acceptance: the service signs with `Jwts.SIG.HS512` (512 bits, 64 bytes), so the constructor rejects any key that decodes to fewer than 64 bytes and accepts one that decodes to 64 bytes or more. The failure message names `spring.security.jwt.secret-key`, HS512 and the 64-byte minimum, and the generation hint is `openssl rand -base64 64`. Every comment or doc that still says 32 bytes or `base64 48` for this key is corrected.
Checks: `JwtServiceSecretValidationTest` — a key that decodes to 32 bytes is rejected, a 128-bit key is rejected, a key that decodes to 64 bytes is accepted; the test fails before the change and passes after it.

### S2 — The password size is validated at the boundary
Acceptance: `RegisterUserRequest.password` and `LoginUserRequest.password` declare `@Size(min = 8, max = 72)` (72 because that is BCrypt's input limit), the controller validates both request bodies with `@Valid`, and an out-of-range password answers 400 with the existing problem-detail shape instead of reaching the service. The validation starter is present if the project does not have it yet. The documented contract (`docs/api/auth-openapi.yaml`) carries the same bounds on both password fields.
Checks: tests covering 7 characters and 73 characters on signup and on login answer 400, and a password inside the range still reaches the service as before; the existing auth tests stay green.

### S3 — Out of scope
No character-class rule (that stays in the UI text), no change to BCrypt or to stored hashes, no change to the invitation or email rules. An operator creating the first admin by SQL must pick a password inside the range, which the task record states.

## Tasks
- T1 — S1 — delegated to gentle-ai-worker — `JwtServiceImpl.kt`, its test, and the comments that repeat the old size. Risk: item 2 (signing key validation).
- T2 — S2 — delegated to gentle-ai-worker — the two request DTOs, `AuthenticationController.kt`, `build.gradle.kts` if the starter is missing, `docs/api/auth-openapi.yaml`, tests. Risk: item 3 (the request contract gains bounds clients must respect).

## Log
L1 — Owner request, relayed by the web agent (verbatim): «OBLIGATORIO — validación del secreto JWT: en JwtServiceImpl firmás con Jwts.SIG.HS512 pero tu chequeo exige MIN_KEY_BYTES = 32 y el mensaje/hint dice openssl rand -base64 48. Con una clave de 48 bytes la app arranca ... pero al generar el token en el primer login JJWT tira WeakKeyException porque HS512 exige ≥512 bits (64 bytes). Pedido: MIN_KEY_BYTES = 64 y el hint con openssl rand -base64 64 (o cambiar la firma a HS256)».
L2 — Owner request, relayed by the web agent (verbatim): «VALIDACIÓN DE PASSWORD DE USUARIO EN LA API: hoy RegisterUserRequest y LoginUserRequest tienen password: String sin restricciones ... Pedido: agregar @Size en los dos DTO (min = 8; max = 72 por el tope de BCrypt en bytes, o 16 si preferís alinear con el texto de la UI) y validar los DTOs con @Valid».
L3 — Decision on L1: keep HS512 and require 64 bytes; the signature algorithm is the existing contract and widening the accepted key size is the smaller change than switching algorithm.
L4 — Decision on L2: `min = 8`, `max = 72`. The UI's 16-character cap is a UI rule; rejecting a longer passphrase at the API would lock out a password the API itself accepted, so the bound is BCrypt's limit.
L5 — Evidence from the web agent: with a 48-byte key the deployed API started and `/v3/api-docs` answered 200, but the first `POST /auth/login` failed with `WeakKeyException`; with `openssl rand -base64 64` the login answered 200 (`alg: HS512`) and `/users/me` 200.
L6 — Verification evidence. T1: `JwtServiceSecretValidationTest` RED before the change (32-byte and 48-byte keys accepted) and GREEN after it (5 tests: empty, 128-bit, 256-bit, 384-bit rejected; 512-bit accepted); the message names `spring.security.jwt.secret-key`, HS512 and the 64-byte minimum with the `openssl rand -base64 64` hint; the JWT hint in `docker-compose.yml` updated. T2: `@field:Size(min = 8, max = 72)` on both request DTOs, `@Valid` on the register and authenticate request bodies, bounds in `docs/api/auth-openapi.yaml`. RED: 7 and 73 characters reached the service (200). After the annotations the failure surfaced as 500 because `GlobalExceptionHandler` had no branch for `MethodArgumentNotValidException`; the parent added that branch, answering 400 with description "The request is not valid" and a detail naming the field and the constraint, so `AuthenticationPasswordBoundTest` (7 and 73 rejected with 400, 8/40/72 still reach the service) and `JwtServiceSecretValidationTest` pass, and the auth slice suites (`AuthenticationControllerEmptyBodyTest`, `AuthenticationFailureProblemDetailTest`, `AuthenticationRegistrationControllerTest`, `AuthenticationControllerRefreshTest`) stay green. The validation starter was not needed: hibernate-validator arrives transitively. Not run here: the `@SpringBootTest` suites, which need the real database this host no longer has.
