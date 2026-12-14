# QA defects — validation, error bodies and the canonical status spelling
Branch: `fix/qa-defects`. Delivery: `ask-on-risk`. Test runner: `./gradlew test` (needs the PostgreSQL at `192.168.0.253:5432/db`, reachable; the suite takes ~50s).

Objective: close the six defects the `vdc_react` QA found outside rehearsals, all of them observed as 500s where the contract declares 400, or as a failure that hides a wrong `detail` from the client.

## Specs

### S1 — `require(...)` is validation and answers 400
Acceptance: `IllegalArgumentException` — the exception every service in this repository throws from `require(...)` — is mapped by `GlobalExceptionHandler` to a `400` with `application/problem+json`, the message as `detail`, and `description: "The request is not valid"`. Nothing new is invented: the advice already maps `InvalidRequestException` that way, and `require` is the dominant validation convention in `inventory`, `auth` and the catalogs. A genuine programming error still reaches the `else` branch as a 500 only if it is *not* an `IllegalArgumentException`.
Checks: `POST /items/instruments` with `"name": "   "` answers 400 with the service's message as `detail` and stores nothing; `POST /people` with `"phone": ""` answers 400 the same way and stores nothing; one existing test that pinned the 500 (`GlobalExceptionHandlerBindingTest`) is updated to pin 400 for this type while keeping its 500 case for an exception nobody declared.

### S2 — An invitation survives a mail failure
Acceptance: `POST /invite` with a valid body (`{"inviteeMail": "...", "groupId": N}`) answers `201` with the invitation (`token`, `inviteeMail`, `groupId`, `createdAt`, `expiresAt`) even when sending the email fails. The invitation is already stored before the send; a mail outage must not make the invitation unreachable, because the token is the only way to create the account and no endpoint reads invitations back. A failed send is logged with the cause, never swallowed silently, and never turns into a 500.
An unknown or inactive group, and a blank invitee, keep answering 404 and 400 respectively (they already throw `EntityNotFoundException` / `require`).
Checks: with a mail service that throws, `POST /invite` answers 201 and the token exists in `public.token` (unused, unexpired); with the real service the same body answers 201; an unknown group answers 404.

### S3 — A person is created with a phone and an active section
Acceptance: `POST /people` accepts neither a blank `phone` nor a group that is not active: both answer 400 with a `detail` naming the field (S1 gives them the status). `PUT /people/{id}` validates a *changed* group the same way, and keeps allowing an unchanged group that has since been deactivated — deactivating a section must not make its members uneditable.
Checks: create with a blank phone → 400, nothing stored; create with an inactive group → 400, nothing stored; update that only renames a member who sits in a deactivated section → 200; update that moves that member to another inactive section → 400.

### S4 — `signup` and `refresh` failures carry a body
Acceptance: every failure of `POST /auth/signup` and `POST /auth/refresh` answers `application/problem+json` with a `detail` that says which failure it was, instead of an empty `400`/`401`. The four signup cases are distinguishable: malformed token, unknown token, expired token, token already used; and the two payload cases: blank phone, unknown played-instrument type. `refresh` distinguishes an invalid or rotated refresh token from an expired one. Status codes do not change.
Checks: each of the six signup failures answers the documented status with a `detail` whose text differs from the others; the refresh failures do the same; no response is empty-bodied.

### S5 — One spelling per status, and it is the stored one
Acceptance: item status is answered exactly as stored — `AVAILABLE`, `ASSIGNED`, `MAINTENANCE` — by `GET /items`, `GET /items/{id}`, both creation responses, both update responses and `GET /items/{id}/history`. The `.lowercase()` calls on the projection are removed. `GET /statuses` already answers the stored spelling, so the three surfaces now agree. `ItemHistory.action` follows the same rule (`ASSIGNED`, `UNASSIGNED`, `LOCATION_CHANGED`, `STATUS_CHANGED`), because a lowercased enum next to an upper-cased one is the same trap one field over.
Checks: the four status-bearing responses answer `AVAILABLE` for a fresh item; the history answers an upper-case `action`; `GET /statuses` is unchanged.

### S6 — An illegal item transition is invalid input
User answer on the shape (verbatim): «la respuesta va a ser 400 con `detail` que nombre el estado actual y el que se pretendía, porque el contrato no declara 409».
Acceptance: `PUT /items/{id}/status` on an assigned item and `PUT /items/assignments` on an item that is not available answer `400` with a `detail` naming what blocked it (the current status and the item's active assignment, or the requirement that an item be available). S1 gives them the status; this spec covers the message being useful rather than a bare `require` string.
Checks: both cases answer 400 with a `detail` that contains the current status; the item and its assignments are unchanged; an available item still assigns and a free item still changes status.

## Tasks

| ID | Spec | Route | Commit |
| --- | --- | --- | --- |
| T1 | S1, S6 — advice maps `require` to 400; the two item transitions name what blocked them | worker A | pending |
| T2 | S3, S5 — people validation and the canonical status spelling | worker A | pending |
| T3 | S2 — an invitation survives a mail failure | worker B | pending |
| T4 | S4 — `signup` and `refresh` failure bodies | worker B | pending |
| T5 | Regenerate `docs/api/auth-openapi.yaml` (2xx/4xx shapes only) and the delta | parent | pending |

## Log

L1 — Request received from the `vdc_react` session (2026-12-10), verbatim in its points:
> **BLOQUEO Q4 — `POST /invite` responde 500**: `POST /invite` con `{"email":"qa.invite1@banda.test"}` como `qa.admin@banda.test` → 500 ... Sin invitación no hay token, y sin token no se puede crear la cuenta. El contrato no expone ninguna lectura de invitaciones, así que no hay otra vía para conseguirlo. Necesito que `POST /invite` funcione (o que me digas cómo obtener un token válido para QA) y, si podés, que devuelva el token o el id para poder usarlo.
> **BLOQUEO Q4 — `/auth/signup` responde 400 con cuerpo vacío**: Con un token inventado ... 400 sin cuerpo. El front no puede distinguir «invitación usada» de «invitación inválida» de «payload mal formado», y la copia por código depende de ese `detail`.
> **QA-B03 — ítems: marca vacía**: `POST /items/instruments` con `"name":""` (o solo espacios) crea el ítem igual. Debería rechazarlo con 400 y `detail`, como hace el resto de los catálogos.
> **QA-B04 — personas: teléfono vacío y grupo inactivo**: `POST /people` acepta `"phone":""` y `"groupId"` de un grupo desactivado, y la persona queda creada. El teléfono es la clave con la que el registro linkea la cuenta, así que una persona sin teléfono nunca podrá registrarse.
> **BLOQUEO Q6 menor — el mismo estado en tres grafías**: `GET /items` devuelve `"available"`, `GET /statuses` devuelve `"AVAILABLE"` y `GET /items/{id}/history` devuelve `"ASSIGNED"`. ... Decime cuál es la canónica.
> **QA-B01 — 500 donde el contrato declara 400**: `PUT /items/37/status {"statusId":3}` sobre un ítem asignado → 500 ..., y `PUT /items/assignments {"personId":900001,"itemId":37}` sobre un ítem en mantenimiento → 500 ... o el estado es ilegal y es 400/409 con `detail`, o es legal y no debería fallar.
> Datos de QA en la base, por si los necesitás: ítems hasta `41`, personas hasta `23`, catálogos hasta `22`, más los ensayos `756`–`760` y `778` y las sedes `238`/`239`. **No los borres sin avisar; son la evidencia.**

L2 — Answers given before implementing:
- Q6 canonical spelling: the stored one, upper case (`AVAILABLE`, `ASSIGNED`, `MAINTENANCE`); `GET /items` is the surface that is wrong.
- `POST /invite` expects `{"inviteeMail", "groupId"}`; the observed request sent `email` and no `groupId`.
- The two 500s of QA-B01 become 400 with a `detail`, not 409: the contract declares no 409 and introducing one there would have to be declared on every item operation.

L3 — Live probes against the running backend (2026-12-10), with the QA admin, because the client's reports and the code disagreed in four places:
- `POST /invite {"inviteeMail":"...","groupId":4}` → **500**, so the body shape is not the only cause. `{"email": ...}` → **400** with a parse `detail`, i.e. the client's 500 was not about `email` alone.
- `POST /items/instruments` with `"name": "   "` → **500** (not persisted), so the defect is the status, not the storage.
- `POST /people` with `"phone": ""` → **500** (not persisted), same reading.
- The advice has no branch for `IllegalArgumentException`, which is what every `require(...)` throws: that one gap explains the three 500s above and both of QA-B01's.

L4 — Explorer evidence (2026-12-10), from `gentle-ai-explore`:
- `InvitationController.kt:26-43` builds the token, sends the mail synchronously and answers the token with 200; `MailServiceImpl.kt:66-81` → `javaMailSender.send` with no try/catch and no async, and the `catch (IllegalArgumentException)` in the controller does not match a `MailException`.
- `TokenService.kt:25-40` stores the invitation before the send, so a failed send leaves a usable token.
- `AuthenticationController.kt:36-56` and `:74-102` answer every failure with `ResponseEntity.badRequest().build()` / `status(UNAUTHORIZED).build()`: no body, no `detail`.
- `ItemService.kt:230,209,140,167` lowercase the status on projection; `InventoryOperationsService.kt:169` lowercases the history action while leaving the status upper case.
- `InventoryOperationsService.kt:35-52,85-99` validate with `require(...)`; `PersonService.kt:40-53,136-167` likewise; none of those exceptions is mapped.

## Specs (third round)

### S7 — An invitation is issued once per person
User decision (verbatim): «vale, que no te deje invitar a una persona que ya ha sido invitada o ya tenga cuenta. Y controlalo para que no se puedan recibir dos invitaciones a la vez.»
Acceptance: `POST /invite` refuses, with `400` and a `detail`, when the invitee email already has an account (`An account with email … already exists`) and when a live invitation (unused) already exists for that email. A second call for the same email and the same section does not create a second invitation: it answers the pending one, with the same token. A pending invitation for a **different** section is refused with a `detail` that names it, because reusing the wrong section silently would invite the person to the wrong place.
"Two at once" is guaranteed by `pg_advisory_xact_lock(hashtext(lower(email)))` taken inside the transaction **before** the check, so two concurrent calls serialise on the email: one creates, the other finds the row. No row lock on `person` or `user`, no new unique index, and no migration: the table already holds duplicate live invitations for one address (three for `qa.q4.link@banda.test`), so an index would fail to build and turn a data problem into a schema problem.
Checks: account exists → 400, nothing created; same section twice → one row, same token, second answer identical; another section → 400 naming the pending one; two concurrent calls for a fresh email → exactly one row, both answers carry the same token.

### S8 — Registration translates the two constraints it can violate
Acceptance: `POST /auth/signup` answers `400` with a `detail` when the insert violates `person_unique` (`The member registered with phone … already has an account`) or `users_email` (`An account with email … already exists`), instead of a 500. Any other integrity violation stays a 500. This closes both the deterministic case — an invitation for an address that already has an account answers 500 today, observed live — and the rare race of two registrations for the same member, without any row lock: the same request twice now always gets the same clear answer.
Checks: an account already using the address → 400 with that `detail` and no second account, the invitation left unused; the member already having an account → the existing 400; the two cases answer different `detail` texts.

## Tasks (third round)

| ID | Spec | Route | Commit |
| --- | --- | --- | --- |
| T6 | S7 — one invitation per person, idempotent, serialised by an advisory lock | worker | pending |
| T7 | S8 — the two constraints answer 400 | worker | pending |
| T8 | Regenerate the document and the delta | parent | pending |

L5 — Third round, received from the owner (2026-12-13):
> vale, que no te deje invitar a una persona que ya ha sido invitada o ya tenga cuenta. Y controlaló para que no se puedan recibir dos invitaciones a la vez.
> Luego, responde a esto. Cuando se registra un usuario que no tenía persona creada, se crea la persona?
> un segundo, mejor que meter un lock y si metemos idempotencia?

L6 — Answer to the person question, and the decisions of this round:
- Registration does **not** create a member. Since `db3dc3d` it refuses with `400 No member is registered with phone …; an administrator has to create the member before the account is registered`. It used to create one, and that is what duplicated the member per signup.
- Idempotency instead of a lock, as the owner proposed: for invitations, the same call twice answers the same invitation; for registration, the same call twice answers the same `400`. The advisory lock is what makes the invitation idempotent under concurrency, and it locks nothing anyone else reads.
- Live probes (2026-12-13): an invitation for an address that already has an account, followed by a signup with a valid token and a free phone, answers **500** with `duplicate key value violates unique constraint "users_email"` in the log. The database holds nine live invitations, three of them for the same address (`qa.q4.link@banda.test`, ids 6, 7, 52), which is why the unique index is not the route.

L7 — Owner correction on the registration rule (2026-12-13), verbatim:
> pues lo del teléfono no debería de funcionar así, la idea era que si cuando alguien se registra, el sistema encuentra que había alguien con ese mismo teléfono y sin user, linkea el usuario con la persona. Y que si no lo encuentra, le deje registrarse y se cree tanto user como person.

S9 — Registration links, or creates, and never duplicates.
Acceptance: with one member holding the phone and no account, the account links to it (the administrator's name and section win; declared instruments are added only when the member has none). With **nobody** holding the phone, the registration creates the member (name from the signup, phone, the section the invitation names, the instruments and their primary) and the account. A member who already has an account is refused with its 400, a phone shared by two members is refused as ambiguous, and two simultaneous registrations of a phone nobody holds create exactly one member: the decision is serialised per phone with `pg_advisory_xact_lock(hashtext(digits))`, the same shape the invitation lock has by address.
Checks: the three branches above, plus a test that the freshly created member holds the phone exactly once.

L8 — What this corrects: the previous round refused a phone nobody had, which the owner had not asked for. The refusal existed only to stop the duplication the old code produced, and it is no longer needed now that the lookup, the creation and the phone lock are in place.
