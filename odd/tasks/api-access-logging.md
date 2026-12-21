# HTTP access logging and richer error logs

Branch: `feat/api-access-logging` (from `master` `6beccb5`). Delivery: `ask-on-risk`. Test runner: `./gradlew test` (toolchain Java 26; needs a reachable PostgreSQL plus `SPRING_DATASOURCE_URL/USERNAME/PASSWORD` and a Base64 `SPRING_SECURITY_JWT_SECRET_KEY` of at least 64 bytes).

Objective: add one INFO access-log line per HTTP request (method, path, status, duration and authenticated user) and richer logging for the handled 4xx/5xx errors in `GlobalExceptionHandler`, without ever logging query strings, headers, request/response bodies or tokens.

## Specs

### S1 — `AccessLogFilter` logs one line per HTTP request
Acceptance: `src/main/kotlin/com/treintaytres/auth/configs/AccessLogFilter.kt` is a `@Component` `OncePerRequestFilter` with a class logger `LoggerFactory.getLogger(AccessLogFilter::class.java)`. It measures the request with `System.nanoTime()` and logs in a `finally` block at INFO, one parameterized SLF4J line per request:
`HTTP <method> <path> -> <status> (<duration>ms) user=<user>`
where `<path>` is `request.requestURI` (never the query string) and `<user>` is the authenticated principal's email (`User.email`), the token principal name when it is not a `User`, or `-` when the authentication is null or anonymous. The query string, headers, request/response bodies and tokens are never logged. `SecurityConfiguration` receives the filter in its constructor and registers it with `.addFilterAfter(accessLogFilter, JwtAuthenticationFilter::class.java)`, so the JWT filter has already put the principal in the SecurityContext while the chain runs and it is still readable when the filter returns.
Checks: `AccessLogFilterTest` asserts one INFO line per request with method, URI, status, `ms` and the `User` email (or token principal name), `-` for anonymous and missing authentication, that the query string is absent from the message, and that a chain that throws still logs the request from the `finally` block.

### S2 — `GlobalExceptionHandler` logs 4xx warnings and 5xx errors with context
Acceptance: `handleException(e: Exception, request: HttpServletRequest)` takes the servlet request (injected by Spring and supported by standalone MockMvc advice). After computing the `ProblemDetail`:
- the catch-all 5xx branch logs `logger.error` with method, `request.requestURI`, status and the exception (stack trace last), while the response stays generic (`detail` `"Unexpected server error"`, never `e.message`);
- every handled 4xx branch logs `logger.warn` with method, path, status and the detail message, with no stack trace attached;
- no bodies or headers are logged, and every existing `ProblemDetail` title, status, detail and property is unchanged.
Checks: `GlobalExceptionHandlerBindingTest` passes `MockHttpServletRequest("GET", "/items")` and asserts with a logback `ListAppender<ILoggingEvent>` that a 4xx (e.g. `InvalidRequestException`) logs one WARN with method/path/status/detail and no throwable, and that an unexpected exception logs one ERROR with the throwable attached while the response detail stays generic.

### S3 — Out of scope
- No raw query string, headers, request/response bodies or tokens in any log line.
- No change to response contracts, statuses, `ProblemDetail` fields or authentication behaviour.
- No new logging dependency or configuration change.

## Tasks
- T1 — S1 — `src/main/kotlin/com/treintaytres/auth/configs/AccessLogFilter.kt`, `SecurityConfiguration.kt`, `src/test/kotlin/com/treintaytres/auth/configs/AccessLogFilterTest.kt`, plus `CatalogReadAuthorizationFilterChainTest.kt` for the new filter bean in its test config.
- T2 — S2 — `src/main/kotlin/com/treintaytres/auth/exceptions/GlobalExceptionHandler.kt`, `src/test/kotlin/com/treintaytres/auth/exceptions/GlobalExceptionHandlerBindingTest.kt`, plus `UnmatchedPathContractTest.kt` for the new request parameter on its direct call.
- T3 — S1, S2 — this record.

## Log
L1 — Owner request (verbatim): «Luego añade logs.» Chosen option: «Peticiones y errores de la API» — access log for every HTTP request (method, path, status, duration, user) plus more detail in 4xx/5xx errors. Line format: `HTTP <method> <path> -> <status> (<duration>ms) user=<user>`, with `path` taken from `request.requestURI` and `user` from the authenticated principal (`User.email`, or the token principal name, or `-` when null/anonymous). Exclusions: query strings, headers, request/response bodies and tokens are never logged; error responses keep their existing `ProblemDetail` shape and the 500 body stays generic.

L2 — Verification evidence. RED observed before implementing: `./gradlew --no-daemon compileTestKotlin` failed with `Unresolved reference 'AccessLogFilter'` in `AccessLogFilterTest` and `CatalogReadAuthorizationFilterChainTest`, and `Too many arguments for 'fun handleException(e: Exception): ProblemDetail'` in `GlobalExceptionHandlerBindingTest` and `UnmatchedPathContractTest`. GREEN after implementing: focused `AccessLogFilterTest` (5 tests), `GlobalExceptionHandlerBindingTest` (7 tests), `CatalogReadAuthorizationFilterChainTest`, `AuthorizationErrorStatusContractTest`, `AcceptNegotiationContractTest` and `SecurityErrorHandlerContractTest` all passed, 0 failures. Full suite `./gradlew --no-daemon test`: 473 tests, 0 failures, 0 errors, 0 skipped across 105 classes (baseline 466 plus 7 new tests), against a fresh throwaway PostgreSQL 17 container `banda-test-db` with database `banda_test` and one `"group"` row id 1 seeded only in that throwaway database, reached from this Mac through an SSH tunnel. No production `banda` database and no existing `banda-db` container was touched; the throwaway container, tunnel and temporary bridge process were removed after the run.
