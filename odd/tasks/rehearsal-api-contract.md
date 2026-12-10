# Rehearsal API contract — five front requests before Block 1
Branch: `feat/rehearsal-api-contract`. Delivery: `ask-on-risk`. Test runner: `./gradlew test` (needs the PostgreSQL 18 at `192.168.0.253:5432/db`, reachable).

Objective: close the five contract gaps the `vdc_react` client reported against `auth-openapi.yaml` v1.0.0, and produce a regenerated document for that client. Scope is the rehearsal domain plus a new, separate venue catalog. No change to the item flow.

## Specs

### S1 — A venue catalog of its own, with coordinates
User decision (verbatim): «la opción a me gusta, pero no hay que mezclar ubicaciones, son distintas» and «El líder elige del catálogo /locations».
Acceptance: a new table `rehearsal_location(id, name, point, active)` and entity `RehearsalLocation` hold rehearsal venues with a name and an optional geometric point (`point`, reusing the existing `PgPointUserType`). The item catalog `location` (`inventory.models.Location`) is **not** modified: no `point` column, no new mapping, no change to `Item` or to the item DTOs. The two catalogs never mix rows.
Endpoint `GET /rehearsal-locations` lists them (any authenticated user), `POST /rehearsal-locations` creates `{name, point?}` and `PUT /rehearsal-locations/{id}` edits `{name, point?, active}` (ADMIN, GROUP_LEADER). A duplicate `name` answers 400. A blank `name` answers 400.
Checks: create → list round-trip returns the name and `{x, y}`; a duplicate name is rejected and no second row exists; `Location` (`/locations`) answers exactly as before the change.

### S2 — The rehearsal references a venue
User decision (verbatim): «El líder elige del catálogo /locations».
Acceptance: `ensayo` gains `location_id bigint NULL REFERENCES rehearsal_location(id)`; `Rehearsal.location` becomes `RehearsalLocation?` and stops mapping the legacy `ensayo.location point` column. The legacy column is kept and made nullable by the migration — the existing point data is **not** dropped and no catalog row is fabricated from it, because a point has no name to derive. `RehearsalRequestDto.location` (`PGpoint`) is replaced by `locationId: Long?`. `RehearsalResponseDto.location` becomes `{id, name, point}` or `null`.
An unknown `locationId` on create or edit answers 404 with a `detail` naming the id. `locationId: null` is accepted (a legado rehearsal keeps no venue).
Checks: create with `locationId` returns the nested venue; create with an unknown id is 404 and creates no row; a rehearsal created without `locationId` still round-trips with `location: null`.

### S3 — `GET /rehearsals/{id}` returns the full detail
Acceptance: any authenticated user reads `RehearsalResponseDto` (`id, title, comment, date, duration, location, state, musicians[], groupIds[]`). `musicians[]` carries **every convoked person**, `{id, name, attendance}`, with the attendance each one has right now — never the caller's row only. `groupIds[]` carries the sections recorded in `ensayo_group` for that rehearsal (empty for a rehearsal that predates the table). An unknown or foreign id answers 404 with the standard `ProblemDetail`.
Checks: a rehearsal seeded with three convoked persons and two marks returns all three with their own values; `groupIds` matches `ensayo_group`; an unknown id is 404 and the body carries `detail`.

### S4 — `PUT /rehearsals/{id}` edits and reconciles the convocation
User decision (verbatim): «PUT reconcilia grupos», plus the preview «Sigue: fila intacta (attendance igual) / Sale: fila borrada (se pierde la marca) / Entra: fila nueva en INVITED / Respuesta: recount de afectados».
Acceptance: the body is the same `RehearsalRequestDto` as `POST /rehearsals` (full replace, not partial). Title, comment, date, duration and `locationId` are overwritten; `state` and `createdBy` are preserved. After the edit the convoked set is exactly the union of the persons of the new `groupIds` and `ensayo_group` is rewritten to those groups: a person in both sets keeps the row **and its attendance**, a person who left loses the row, a person who entered gets a row in `INVITED`. The response is `RehearsalUpdateResponseDto` = `{rehearsal: RehearsalResponseDto, convocation: {retained, removed, invited}}` so the client can report what it changed. No email is sent by an edit. The overlap check runs again and must exclude the rehearsal being edited.
Checks: editing only the title leaves every attendance row untouched and reports `retained = N, removed = 0, invited = 0`; removing a section deletes exactly its persons' rows and leaves the other marks intact; adding a section inserts only newcomers in `INVITED`; saving a rehearsal onto its own date succeeds, while saving it onto another rehearsal's slot answers 400; an unknown id is 404.

### S5 — The state is moved by an operation
User decision (verbatim): «Igual pero con reapertura (corrección)».
Acceptance: `PUT /rehearsals/{id}/state` takes `{state}` (ADMIN, GROUP_LEADER) and answers the full `RehearsalResponseDto`. Allowed transitions: `SCHEDULED → IN_PROGRESS | CANCELLED`, `IN_PROGRESS → FINALIZED | CANCELLED`, `FINALIZED → IN_PROGRESS`, `CANCELLED → SCHEDULED`. Re-sending the current state is a 200 no-op. Any other transition answers 400 with a `detail` that names the current state, the requested one and the allowed ones. Attendance rows are never touched by a state change. An unknown id is 404.
Checks: each allowed edge moves the state; a re-send is a no-op 200; one forbidden edge per state answers 400 with a detail listing the allowed targets; a state change leaves `person_ensayo` untouched; `MUSICIAN` gets 403.

### S6 — The wire format of `Instant` and `duration` is documented and asserted
Acceptance: the generated document types `Instant` as `type: string, format: date-time` with the example `2026-12-08T20:00:00Z` instead of the present `type: object` with no properties. `duration` keeps `format: partial-time` and gains the example `01:30`. A test asserts the exact bytes the app produces for `date` and `duration` in a response, and that a request written as `2026-12-08T20:00:00Z` and as an offset form are both accepted and stored as the same instant. A numeric epoch is accepted only if the running configuration accepts it — the test observes it, and the document states what was observed, not what is assumed.
Checks: the JSON captured from a real response matches the documented examples; both ISO forms are accepted; the assertion on the epoch form matches the observed behaviour and is written as such.

### S7 — The failure contract and the operation ids reach the client
Acceptance: the regenerated document carries `ProblemDetail` in `components.schemas` and, on every authenticated operation, the 400/401/403/404 responses referencing it — the customizer at `auth/configs/OpenApiConfiguration.kt` already declares them, so their absence means the generation step, not the contract, must be fixed. Every rehearsal and rehearsal-location operation declares an explicit `@Operation(operationId=...)` so the client's generated names are stable: `createRehearsal`, `listRehearsals`, `getRehearsal`, `updateRehearsal`, `deleteRehearsal`, `updateRehearsalState`, `takeAttendance`, `respondToRehearsal`, `listRehearsalMembers`, `addRehearsalMembers`, `removeRehearsalMembers`, `listRehearsalLocations`, `createRehearsalLocation`, `updateRehearsalLocation`.
Delivery: the regenerated YAML lands at `docs/api/auth-openapi.yaml` in this repository and is accompanied in the Log by the list of operation ids added, renamed and removed relative to `vdc_react`'s vendored `1.0.0`.
Checks: the generated file contains the fourteen operation ids, `ProblemDetail` and the four failure responses; `info.version` is bumped.

## Tasks

| ID | Spec | Route | Commit |
| --- | --- | --- | --- |
| T1 | S1, S2 (storage) — `V6__rehearsal_location.sql`, `RehearsalLocation`, repository, `Rehearsal.location` FK | worker | `a0a97ce` |
| T2 | S1 (routes) — `/rehearsal-locations` GET/POST/PUT + DTOs + tests | worker | `a0a97ce` |
| T3 | S2, S3 (shapes) — `RehearsalRequestDto.locationId`, `RehearsalResponseDto.location`/`groupIds`, `POST` adapted + tests | worker | `a0a97ce` |
| T4 | S3 — `GET /rehearsals/{id}` + service detail query + tests | worker | `588a706` |
| T5 | S4 — `PUT /rehearsals/{id}` with reconciliation, recount, overlap exclusion + tests | worker | `588a706` |
| T6 | S5 — `PUT /rehearsals/{id}/state` with the transition table + tests | worker | `588a706` |
| T7 | S6, S7 — `Instant`/`duration` schema and examples, operation ids, failure contract | worker | `588a706` (operation ids), docs commit (schemas) |
| T8 | S7 (delivery) — regenerate `docs/api/auth-openapi.yaml` and the operation-id diff | parent | docs commit |

Slice boundaries, recorded because each commit is past the ~400-line review slice: `a0a97ce`
carries S1+S2 (1027 lines, most of it the catalog and venue tests); `588a706` carries S3+S4+S5
(1146 lines, three routes that the planilla needs as one flow, each with its own test class);
the docs commit carries the generated document and this file.

## Log

L1 — Request received verbatim from the `vdc_react` session (2026-12-08):

> Contrato de ensayos — cinco pedidos del front (vdc_react) antes de implementar el Bloque 1
>
> Vengo del front `vdc_react` (Next 16). Estamos sincronizados con la spec que exportaste: `auth-openapi.yaml` v1.0.0, 62 operationIds, 45 paths, 63 schemas, vendoreada en `docs/api/auth-openapi.yaml`, y de ella generamos `src/lib/api/schema.d.ts`. Estoy por implementar ensayos y asistencia. Estos cinco puntos me bloquean o me fuerzan a adivinar; todos con evidencia de tu propia spec (líneas de la copia vendoreada).
>
> CONTEXTO DE PRODUCTO QUE CAMBIA EL PEDIDO 1
> La app es de gestión primero. El dueño crea las personas (con teléfono) y recién después esas personas se registran; el registro pide el teléfono y linkea `User` ↔ `Person`. Por eso la asistencia NUNCA puede ser "la del usuario autenticado": tiene que ser la de cada persona convocada, leída por un ADMIN o GROUP_LEADER que no es el músico. Si el read devuelve solo la marca de quien llama, no me sirve.
>
> 1) `GET /rehearsals/{id}` — falta el read de detalle. Hoy en `/rehearsals/{id}` solo hay `DELETE` (185-201). El detalle completo solo sale de la respuesta del `POST`, y `GET /rehearsals` devuelve `PersonRehearsalResponseDto[]` (`id, title, date, state, attendance`): sin `comment`, `duration`, `location` ni `musicians[]`. Necesito `GET /rehearsals/{id}` → `RehearsalResponseDto` (`id, title, comment, date, duration, location, state, musicians[]`), y que `musicians[]` traiga `{id, name, attendance}` de TODAS las personas convocadas. Sumá `groupIds` si es barato: la convocatoria es por grupo y quiero mostrar de dónde salió la nómina. Impacto: sin esto no puedo reabrir la planilla con las marcas ya puestas (solo lectura + corrección) ni calcular qué ensayos del mes quedaron sin registrar.
>
> 2) Mover el estado del ensayo. `state` existe con enum `SCHEDULED/IN_PROGRESS/FINALIZED/CANCELLED` (1585-1588) pero ninguna operación lo cambia. Elegí una y decime cuál: a) `PUT /rehearsals/{id}/state` con `{state}`, transiciones permitidas y quién puede hacerlas; o b) si el estado se deriva, la regla exacta. Impacto: hoy derivo los tres modos de la planilla del reloj del navegador, y `CANCELLED` solo es alcanzable borrando.
>
> 3) Ubicación del ensayo: necesita nombre, y el catálogo necesita coordenadas. La misma idea está modelada de dos formas: `Item.location` → `Location` (`{id, name, active}`, 1300-1312), pero `RehearsalRequestDto.location` y `RehearsalResponseDto.location` → `PGpoint` (`x, y, isNull, type, value`, 1499-1516), sin nombre. La UI que vamos a construir es un botón con el NOMBRE de la ubicación que al pulsarlo abre la app de mapas del dispositivo en ese punto. Decisión del owner: sin mapa embebido. Eso pide dos cosas que hoy no existen juntas: un nombre en la ubicación del ensayo → `PGpoint` no lo tiene; coordenadas en la ubicación del catálogo → `Location` tampoco las tiene. Pedido, en orden de preferencia: a) `RehearsalResponseDto.location` → `Location` (nombre) más el punto cuando exista —dos campos, o `Location.point` nullable—, y `RehearsalRequestDto` aceptando `locationId` en vez de exigir un `PGpoint` completo. Queda alineado con items. Ojo: agregar `point` a `Location` toca también el flujo de ítems, decime si eso te complica. b) Si preferís un solo campo: `PGpoint` gana `name`, y el request acepta nombre + x/y. Y decidime quién produce el punto: ¿el líder elige del catálogo de `/locations`, lo escribe a mano, o es el GPS del dispositivo al crear el ensayo?
>
> 4) Editar un ensayo: falta la operación. Hay `POST /rehearsals` (alta) y `DELETE /rehearsals/{id}`, pero no hay forma de corregir título, comentario, fecha, duración, ubicación ni grupos de un ensayo ya creado. Un ensayo mal cargado hoy solo se arregla borrando y rehaciendo, y eso se lleva la asistencia. Necesito `PUT /rehearsals/{id}` con el mismo `RehearsalRequestDto` (o `PATCH` con campos opcionales, decime cuál preferís), y qué pasa con las marcas de asistencia ya tomadas al cambiar `groupIds` (¿se conservan las de quienes siguen, se pierden las de quienes salen?).
>
> 5) Formato de cable de `Instant` y errores documentados. `Instant` está declarado `type: object` sin propiedades, así que el cliente lo genera como `Record<string, never>` y castea. Necesito un ejemplo real de request aceptado para `date`: ¿ISO-8601 UTC (`2026-12-08T20:00:00Z`), con offset, o epoch? ¿Y `duration` como `partial-time` (`01:30`)? Aparte: la spec nueva viene sin `ProblemDetail`, sin respuestas 4xx y sin `securitySchemes`. Mi clasificador lee el cuerpo como `unknown`, así que no se rompe, pero el mapeo de copy (inválido / sin permiso / no encontrado / error del servidor) depende de que documentes `detail` y los códigos por operación.
>
> CÓMO ME DEVOLVÉS LA RESPUESTA: El `auth-openapi.yaml` actualizado (o el diff) más la lista de `operationId` renombrados, eliminados y nuevos. Mi cliente se genera desde la spec, así que con eso regenero tipos y wrappers en una sola pasada. Si alguno de los cinco no es viable, decime igual cuál y por qué: diseño en consecuencia en vez de asumir.

L2 — Decisions taken by the owner in this session (verbatim answers):
- Item 3: «la opción a me gusta, pero no hay que mezclar ubicaciones, son distintas».
- Item 3b: «El líder elige del catálogo /locations».
- Item 2: «Igual pero con reapertura (corrección)».
- Item 4: «PUT reconcilia grupos» with the preview «Sigue: fila intacta (attendance igual) / Sale: fila borrada (se pierde la marca) / Entra: fila nueva en INVITED / Respuesta: recount de afectados».

L3 — Explorer evidence (2026-12-08), from `gentle-ai-explore`:
- `GET /rehearsals/{id}`, `PUT /rehearsals/{id}` and any state operation do not exist. `RehearsalController.kt:19-77` has `create`, `addPersons`, `removePersons`, `delete`, `list`, `listPersons`.
- `RehearsalRequestDto.kt:16-24` types `location: PGpoint` with `PgPointDeserializer`; `RehearsalResponseDto.kt:12-27` types `location: PGpoint` and has no `groupIds`.
- `Rehearsal.kt:32-34` maps `location: PGpoint` over `columnDefinition = "point"`; `V1__baseline.sql:138` declares `location point NOT NULL`. `inventory/models/Location.kt:12-22` has `id, name, active` and no coordinates.
- `state` is never written after insert (only the entity default at `Rehearsal.kt:39`).
- `PersonRehearsalServiceImpl.takeAttendance` already writes per `personId`; the caller-scoped write is `respond`.
- No `@Operation` annotation exists anywhere in `src/main`, so springdoc derives operation ids from method names.
- The document is served at runtime by springdoc only; nothing in this repository writes `auth-openapi.yaml`, and `docs/` does not exist.
- `vdc_react`'s vendored copy was generated from an older build: `Instant` is `object{}`, and `components.schemas.ProblemDetail` and every 4xx response are absent although `OpenApiConfiguration.kt` declares them in this tree.
- Tests: `@SpringBootTest` + `@Transactional` + `MockMvcBuilders.standaloneSetup(realController)` with raw SQL seeds through `JdbcTemplate`; a live PostgreSQL is required (`application.yml:5-9`).

L4 — Implementation evidence (worker, 2026-12-09), and the two observations that corrected S6:
- TDD: 13 venue tests and 7 detail/wire-format tests observed RED first; the first captured response showed `"duration":"01:30:00"` where the spec text expected `01:30`, so the documented example follows the observation.
- Wire format observed through the app's own HTTP stack: `date` is answered `2026-12-08T20:00:00Z`; the offset form `2026-12-08T21:00:00+01:00` is accepted and stored as the same instant; a numeric epoch (`1796760000`) is accepted as epoch seconds — the spec text assumed rejection and was wrong, so the document states acceptance.
- Focused runs green: venues 14, detail+wire 7, update 9, state 6, document+openapi 11, preserved suites (convocation 8, deletion 8, members 5, authorization, attendance 13, attendance rules 3, migrations) all green.

L5 — Parent corrections after reviewing the delivered diff:
- `RehearsalLocationResponse` gained `active`. The list returns retired venues so a leader can reopen one; without the flag the client could not filter them out of the picker.
- `POST /rehearsals` on a taken slot now throws `InvalidRequestException` (400 with the message as `detail`) instead of a bare `Exception` (500). The create path is the one the client uses most, and a 500 there is a contract gap of exactly the kind request 5 named; `RehearsalConvocationTest` now pins the type as well as the message.
- Slice boundaries and commits recorded in the Tasks section. `588a706` keeps the three new operations together because the planilla uses them as one flow.

L6 — Operation ids the client must regenerate against (delta vs the vendored `1.0.0`):

Renamed (7), same method and path, different id:

| Method | Path | 1.0.0 | 1.1.0 |
| --- | --- | --- | --- |
| GET | `/rehearsals` | `list` | `listRehearsals` |
| POST | `/rehearsals` | `create` | `createRehearsal` |
| DELETE | `/rehearsals/{id}` | `delete` | `deleteRehearsal` |
| PUT | `/rehearsals/add/{id}` | `addPersons` | `addRehearsalMembers` |
| PUT | `/rehearsals/remove/{id}` | `removePersons` | `removeRehearsalMembers` |
| GET | `/rehearsals/{id}/members` | `listPersons` | `listRehearsalMembers` |
| PUT | `/rehearsals/{id}/response` | `respond` | `respondToRehearsal` |

Added (6): `getRehearsal` (`GET /rehearsals/{id}`), `updateRehearsal` (`PUT /rehearsals/{id}`),
`updateRehearsalState` (`PUT /rehearsals/{id}/state`), `listRehearsalLocations`
(`GET /rehearsal-locations`), `createRehearsalLocation` (`POST /rehearsal-locations`),
`updateRehearsalLocation` (`PUT /rehearsal-locations/{id}`).
Unchanged: `takeAttendance`. Removed: none. Every other operation keeps the id it had.
Totals: 45 paths → 48, 62 operation ids → 68.

L7 — Known behaviour the client has to show, found by the independent verifier:
- An edit reconciles the convocation against the sections, so a person added individually with
  `PUT /rehearsals/add/{id}` who belongs to no convoked section is **removed by the next edit**,
  with their mark. That is the owner's rule taken literally ("the convoked set is exactly the
  union of the sections"), and it is invisible in the `retained/removed/invited` preview unless
  the client compares against the people it knows. Documented in `RehearsalUpdateResponseDto`.
- Venue names are compared case-insensitively in the service while the unique index is
  case-sensitive: two concurrent creations differing only in case could both persist. The
  service rejects the sequential case, which is the one the UI produces.
- `PUT /rehearsals/users` was unmapped and now resolves to `PUT /rehearsals/{id}`, answering 400
  `Parameter 'id' must be a valid Long`. No operation was lost.
- The generated YAML is not byte-reproducible: a regenerated document differs only in the
  property order of the `User` schema.

## Specs (second request)

### S8 — The musician's answer and the leader's mark are two fields
User decision (verbatim): «Para tener un control de lo que dijo que iba a hacer y lo que terminó haciendo.»
Acceptance: `person_ensayo` stores `response` (`INVITED | CONFIRMED | DENIED`) and `attendance` (`PENDING | ATTENDED | MISSES`) as two independent facts. `respond` (`PUT /rehearsals/{id}/response`) writes only `response`, accepting all three values so an answer can be withdrawn, and never touches the mark. `takeAttendance` (`PUT /rehearsals/{id}/attendance`) writes only the mark, accepting `PENDING` so the leader can clear one, and never touches the answer. The old cross-refusals disappear with the shared column: a mark no longer erases an answer, and an answer no longer overwrites a mark.
`RehearsalResponseDto.musicians[]` carries `{id, name, response, attendance}`; `GET /rehearsals/{id}/members` and `GET /rehearsals` carry both fields too. `respond`'s body field is `response`, not `attendance`.
Checks: marking `ATTENDED` on a `CONFIRMED` row leaves `response=CONFIRMED`; answering `DENIED` on an `ATTENDED` row leaves `attendance=ATTENDED`; clearing a mark back to `PENDING` works; a musician still cannot write another person's row (403).

### S9 — The migration keeps what the single column still knows
Acceptance: `V7` creates `member_response` and `attendance_mark`, renames `person_ensayo.attendance` to `attendance_legacy` (kept, made nullable, never dropped), adds `response NOT NULL DEFAULT 'INVITED'` and `attendance NOT NULL DEFAULT 'PENDING'`, and backfills: `CONFIRMED → response=CONFIRMED`, `DENIED → response=DENIED`, `ATTENDED → attendance=ATTENDED`, `MISSES → attendance=MISSES`, everything else to the defaults. `ATTENDED`/`MISSES` rows get `response=INVITED` because the old schema destroyed the answer when the mark was written: `INVITED` means "no answer recorded", which is the truth, and no `CONFIRMED` is fabricated.
Checks: seeded legacy rows of each of the five old values come back with the mapped pair; a row counted before and after the migration keeps its identity; `attendance_legacy` still holds the original value.

### S10 — The profile counts both facts
Acceptance: `MemberAttendanceYearResponse` keeps `convoked`, `confirmed`, `denied`, `attended`, `missed`, adds `noAnswer` (response `INVITED`), `unmarked` (attendance `PENDING`) and `confirmedButMissed` (response `CONFIRMED` and attendance `MISSES`), so "said they would come and did not" is countable per year. The four existing counters keep counting what they counted.
Checks: a hand-computed fixture with one row per combination matches every counter; `confirmed + denied + noAnswer = convoked` and `attended + missed + unmarked = convoked`.

## Tasks (second request)

| ID | Spec | Route | Commit |
| --- | --- | --- | --- |
| T9 | S9, S8 (storage) — `V7`, enums, entity, migration contract test | worker | `1f34100` (code), the document commit (`docs(api): regenerate the contract as 1.2.0`) |
| T10 | S8 (routes) — `respond`/`takeAttendance` split, response DTOs, adapted tests | worker | `1f34100` (code), the document commit (`docs(api): regenerate the contract as 1.2.0`) |
| T11 | S10 — profile counters | worker | `1f34100` (code), the document commit (`docs(api): regenerate the contract as 1.2.0`) |
| T12 | Regenerate `docs/api/auth-openapi.yaml` and the schema delta | parent | `1f34100` (code), the document commit (`docs(api): regenerate the contract as 1.2.0`) |

L8 — Second request received verbatim from the `vdc_react` session (2026-12-09):

> Sexto pedido sobre el contrato de ensayos: separar la respuesta del músico de la asistencia del líder
>
> Sumo un punto a los cinco que ya te mandé, y este nace de haber dibujado la hoja de asistencia completa.
>
> EL PROBLEMA
> Hoy `Member` tiene un solo campo, `attendance`, con cinco valores: `INVITED`, `CONFIRMED`, `DENIED`, `ATTENDED`, `MISSES` (spec vendoreada, schema `Member` y `RehearsalResponseDto.musicians`). Ese campo mezcla dos actos de dos personas distintas: `respond` (`PUT /rehearsals/{id}/response`) es lo que contesta el músico; `takeAttendance` (`PUT /rehearsals/{id}/attendance`, `AttendanceMarkRequestDto[]`) es lo que marca el líder. Con un solo campo, en cuanto el líder marca `ATTENDED` desaparece el `CONFIRMED`: se pierde para siempre el hecho de que esa persona había dicho que venía. No se puede distinguir «confirmó y vino» de «no contestó y apareció», ni contar quién confirma y después no aparece.
>
> LO QUE PIDE EL OWNER, TEXTUAL
> «Para tener un control de lo que dijo que iba a hacer y lo que terminó haciendo.»
>
> LO QUE NECESITO
> Dos campos separados en el miembro del ensayo, y los dos devueltos por el read de detalle del pedido 1: `response`: la respuesta del músico — `INVITED` / `CONFIRMED` / `DENIED`; `attendance`: la marca del líder — `PENDING` / `ATTENDED` / `MISSES`. Y cada operación escribe solo el suyo: `respond` toca `response` y nunca `attendance`; `AttendanceMarkRequestDto` lleva solo la marca y nunca la respuesta.
> Decime también: 1) Si preferís otra forma —por ejemplo mantener un campo de estado y agregar un `confirmedAt` o un `wasConfirmed`— decime cuál y por qué; lo que no me sirve es perder el dato. 2) Si la base hoy tiene una sola columna con ese enum, la migración que planeás y cómo se leen las filas ya guardadas (¿las `CONFIRMED` existentes pasan a `response=CONFIRMED, attendance=PENDING`?). 3) Si los contadores por año de `MemberProfileResponse` pueden contar los dos hechos (asistencias y confirmaciones incumplidas) o si eso queda para después.
> CÓMO ME DEVOLVÉS LA RESPUESTA: Igual que los cinco anteriores: el `auth-openapi.yaml` actualizado (o el diff) más la lista de `operationId` y schemas renombrados, eliminados y nuevos. Con esto la hoja queda cerrada: el líder marca solo vino / no vino, la respuesta del músico se lee al lado como etiqueta, y la vista de asistencia registrada muestra las dos cosas por persona.

L9 — Answers given to the three questions, before implementing:
1. Two fields, not a flag: `confirmedAt`/`wasConfirmed` keeps one state column that two writers still race on and cannot express "denied" versus "never answered" without a second field anyway. Two independent columns make each writer own exactly one fact, and every combination the owner wants to count becomes readable without derivation.
2. Migration in S9. Legacy `CONFIRMED → response=CONFIRMED, attendance=PENDING` as asked; `ATTENDED`/`MISSES` get `response=INVITED` because the old schema overwrote the answer when the mark was written — that information is gone, and `INVITED` is the honest "no answer recorded". The legacy column stays, nullable, with its values.
3. Yes, in this change (S10): the per-year counters report both facts plus `confirmedButMissed`, so "said they would come and did not" is one number per year instead of a client-side cross-tab.

L10 — Schema delta for the client, version `1.2.0` (was `1.1.0`; the bump marks the breaking rename):
- `Member` (in `RehearsalResponseDto.musicians[]`): `attendance` narrows to `PENDING | ATTENDED | MISSES` and a new `response` (`INVITED | CONFIRMED | DENIED`) joins it; both required.
- `AttendanceResponseRequestDto`: property `attendance` **renamed** to `response`; enum now `INVITED | CONFIRMED | DENIED`; required becomes `[response]`. Breaking rename.
- `AttendanceMarkRequestDto`: `attendance` narrows to `PENDING | ATTENDED | MISSES`; `PENDING` is now writable, so a mark can be cleared.
- `PersonRehearsalResponseDto` (`GET /rehearsals`): adds `response`, required.
- `RehearsalPersonResponseDto` (`GET /rehearsals/{id}/members`): adds `response`, required.
- `MemberAttendanceYearResponse`: adds `noAnswer`, `unmarked`, `confirmedButMissed` (int32), all required.
- Paths, operation ids and every other schema are unchanged: 48 paths, 68 operation ids, same names.
- Behaviour the client can now rely on: marking never erases an answer and answering never erases a mark, in either order; the leader can return a mark to `PENDING`; a member can return their answer to `INVITED` (withdraw).
- One lost detail, stated so the client does not promise it: a request that sends a value outside an enum is now a 400 from the body parser (`description: The request body is missing or unreadable`) instead of the old per-value refusal message. The enums are the contract.
- A caller with no linked person still gets 400 (`The authenticated user has no linked person…`), not 404: that behaviour predates this change and is pinned by a test.

L11 — Independent verification of S8-S10: all three met (14 probes green, document regenerated and diffed, 347 tests green, no regression in the earlier five commits). Two findings acted on and two accepted:
- Acted on: `V7` renamed the legacy column but kept its `DEFAULT 'INVITED'`, so a row written after the split was stamped with a legacy value that never existed. `V8__drop_legacy_attendance_default.sql` drops it, and `V7MemberResponseMigrationTest` now asserts the real column has no default.
- Acted on: the document is regenerated as `1.2.0` rather than reusing `1.1.0`, because `AttendanceResponseRequestDto.attendance → response` is a breaking rename.
- Accepted: a body that still sends the old `attendance` field on `respond` is answered 200 with the field ignored (Jackson's default), not 400; L10 declares the rename breaking, so the client must regenerate.
- Accepted: `PersonRehearsalResponseDto.response/attendance` stay plain `string` in the document (a JPQL projection casts them), while `Member` carries the enums. Pre-existing for `attendance`, not introduced here.
- Accepted: `V7`'s `RENAME COLUMN` has no idempotency guard. Flyway applies it once, which is the rule every file in this repository follows; editing an applied migration is what breaks the checksum, so the follow-up went into `V8`.

## Specs (third request)

### S11 — The listing's scope is stated and usable
Acceptance: `GET /rehearsals` answers every rehearsal to `ADMIN` and `GROUP_LEADER`, and only the ones the caller's person is convoked to for `MUSICIAN`. Today it answers the caller's own convocations for everybody, so a leader whose section was not convoked sees an empty month and cannot run the sheet. No information is protected by the old filter: any authenticated user can already read any rehearsal's detail and members. A caller with no linked person still answers an empty list instead of failing.
Checks: a leader outside the convocation sees the rehearsal and can read it; a musician sees only their own; an account with no person gets `[]`.

### S12 — The caller can be identified
Acceptance: `GET /users/me` answers `{id, name, email, role, personId, groupId}`. `role` is `ADMIN | GROUP_LEADER | MUSICIAN`; `personId` is the linked `person` or `null`; `groupId` is that person's section or `null`. With those three the client computes `mayMark = role == ADMIN || (role == GROUP_LEADER && groupId != null && rehearsal.groupIds.contains(groupId))`, which is exactly what `takeAttendance` enforces.
Checks: each of the three roles is answered as stored; an account with no person answers `personId: null` and `groupId: null`; `GET /users/` keeps its shape.

### S13 — The point is documented as the two numbers it is
Acceptance: the generated document types `PGpoint` as `{x: number(double), y: number(double)}` with both required, instead of the class's own `isNull`/`value`/`type`/`location`. The description states that `x` is the **longitude** and `y` the **latitude** (the value is built as `PGpoint(longitude, latitude)` and PostgreSQL stores `(x, y)`), and that omitting `point` or sending `null` means "no coordinates" — a body sending `{"isNull": true}` is rejected by the deserializer, which requires `x` and `y`.
Checks: the document carries the two properties and the description; `{"isNull": true}` answers 400; `null` and an omitted field both store no point.

### S14 — One read draws the month
Acceptance: `PersonRehearsalResponseDto` gains `convoked` (rows the rehearsal has), `marked` (rows whose mark is not `PENDING`) and `attendanceRecorded` (`marked > 0`), so the client knows which finished rehearsals still have no attendance registered without one detail read per rehearsal. The counts are per rehearsal, not per caller, and are read for the whole listing in one grouped query.
Checks: a rehearsal with three convoked and two marked answers `convoked: 3, marked: 2, attendanceRecorded: true`; a rehearsal with three convoked and none marked answers `marked: 0, attendanceRecorded: false`; the listing issues no per-rehearsal query.

## Tasks (third request)

| ID | Spec | Route | Commit |
| --- | --- | --- | --- |
| T13 | S11, S14 — listing scope and counts | worker | the code commit (`feat(rehearsal): scope the month, identify the caller`) |
| T14 | S12 — `GET /users/me` identity | worker | the code commit |
| T15 | S13 — `PGpoint` documented | worker | the code commit |
| T16 | Regenerate the document as 1.3.0 and the delta | parent | the document commit |

L12 — Third request received from the `vdc_react` session (2026-12-09), verbatim in its five points:
> 1) SEXTA, YA PEDIDA: SEPARAR RESPUESTA Y ASISTENCIA. Sigue igual: `Member.attendance` y `AttendanceMarkRequestDto.attendance` comparten un solo enum de cinco valores, así que marcar `ATTENDED` borra el `CONFIRMED`. El owner lo pidió explícitamente («control de lo que dijo que iba a hacer y lo que terminó haciendo»). ¿Está en tu rama y el mensaje cruzó, o falta implementarlo? Con que me digas cuál de las dos, planifico.
> 2) ALCANCE DE `GET /rehearsals`. La operación no trae descripción ni parámetros y devuelve `PersonRehearsalResponseDto[]`. ¿Un `ADMIN` o un `GROUP_LEADER` recibe **todos** los ensayos o solo aquellos a los que está convocado? Si es solo lo suyo, un líder que no pertenece al grupo convocado ve el mes vacío y no puede llevar la asistencia. Decime cuál es la regla real; yo ya escribí la lectura para renderizar lo que venga, pero necesito saber si lo que viene es completo.
> 3) QUIÉN ES QUIEN LLAMA: ROL Y PERSONA. `GET /users/me` devuelve `{id, name, email}` sin autoridades, y los roles solo aparecen en `GET /users/`, que lista a todo el mundo. Tampoco hay nada que ligue la cuenta con su `Person`. Consecuencia: la pantalla **no puede saber si quien mira es el líder** ni cuál de las filas de la nómina es la suya. Necesito una de estas dos, decime cuál preferís: a) `GET /users/me` devuelve además `role` (`ADMIN`/`GROUP_LEADER`/`MUSICIAN`) y `personId`; o b) el detalle del ensayo devuelve, para quien llama, `{myPersonId, mayMark}`. Sin esto la hoja no se puede poner en solo lectura para los músicos: hoy el front no tiene forma de decidirlo.
> 4) SEMÁNTICA DEL PUNTO DE LA UBICACIÓN. `RehearsalLocationRequestDto.point` es `PGpoint | null` y `PGpoint` trae `x`, `y`, `isNull`, `value`, `type` y un `location` anidado deprecado. Dos preguntas concretas: a) ¿Cómo se expresa «sin coordenadas»: omitir `point`, mandar `point: null`, o `{isNull: true}`? b) ¿`x`/`y` son (latitud, longitud) o (longitud, latitud)? El botón abre la app de mapas del teléfono, así que invertirlos manda al líder al otro lado del mundo. Con el orden y la forma exacta me alcanza.
> 5) EVITAR UN N+1 EN EL MES. Para saber qué ensayos del mes quedaron «sin cerrar» (finalizados y sin asistencia registrada), el front tiene que pedir `GET /rehearsals/{id}` por cada ensayo finalizado del mes, porque la fila del listado no dice si la asistencia está registrada. En un mes con diez ensayos son diez reads extra por render. ¿Podés agregar a `PersonRehearsalResponseDto` un campo tipo `attendanceRecorded` (o el conteo de marcas)? Con eso el mes se dibuja con un solo read.
> Cuando puedas, mandame el `auth-openapi.yaml` actualizado con el delta de operationIds y schemas, como la vez pasada. El front está encolado detrás de las respuestas 1 y 3: son las dos que cambian la forma de la pantalla.

L13 — Answer to point 1, before any new code: it is already implemented and delivered on the branch
(`1f34100`, document `7aea352`, plus `fe0c43b`), and the regenerated document is `1.2.0`. The
front's copy was `1.1.0`, so the two messages crossed; nothing is missing.

L14 — Answers to the five points, and what changed for them:
1. Already implemented and delivered before this message arrived: `1f34100` (code), `7aea352` (document 1.2.0), `fe0c43b` (legacy default). The front's copy was 1.1.0, so the two messages crossed. Nothing was missing.
2. The real rule was "only what the caller's person is convoked to", for every role — which is why a leader saw an empty month. It is now S11: `ADMIN` and `GROUP_LEADER` read every rehearsal, `MUSICIAN` only their own. Nothing was protected by the old filter, because detail and members were already readable by any authenticated user.
3. Chosen (a): `GET /users/me` answers `{id, name, email, role, personId, groupId}`. Option (b) would have made every screen ask a rehearsal to learn who is looking. `groupId` was added beyond the request because `mayMark` cannot be computed without it: `mayMark = role == ADMIN || (role == GROUP_LEADER && groupId != null && rehearsal.groupIds.contains(groupId))`, which is exactly what `takeAttendance` enforces.
4. `point` is `{x, y}` and nothing else: omitting it or sending `null` means no coordinates, and `{"isNull": true}` answers 400 because the deserializer requires both numbers. `x` is the **longitude** and `y` the **latitude** — the venue is built as `PGpoint(longitude, latitude)`, so a Madrid venue is `{x: -3.7038, y: 40.4168}`. The document now types it that way instead of showing the driver's class.
5. `PersonRehearsalResponseDto` gains `convoked`, `marked` and `attendanceRecorded`, read for the whole listing in one grouped query, so the month is one read.

L15 — Found while implementing, not fixed, needs a decision:
- `GET /users/` answers **500** today, before any of this work, in two ways that depend on the row order of `findAll()`: `UninitializedPropertyAccessException` on `User.person` (`User.kt:60`) for a login with no person, and a JSON nesting depth of 1001 from the `Person.user` ↔ `User.person` recursion. The front mentioned that route as the only place roles appeared, so it is worth its own task; it was left untouched because fixing it means inventing a response shape the request did not ask for.
- `GET /rehearsals` answers the whole `ensayo` table to organisers, with no date filter and no paging: the month is filtered by the client. A `from`/`to` filter is the obvious next step and was not requested. The order is now by `date` so two identical reads answer the same list.
- The listing now answers `response`/`attendance` as `null` for a rehearsal the caller is not convoked to, instead of the worker's first version (`INVITED`/`PENDING`), which would have rendered "invited" badges for a month of rehearsals the caller was never invited to. Same principle as the migration: do not state a fact nobody recorded.

L16 — Independent verification of S11-S14: all four met, no regression, 364 tests green, document regenerated and diffed (only the known `User` property-order noise). Three findings, all acted on or recorded:
- Acted on: an `ADMIN` with no linked person answered `[]`, which hides the whole band from the one role allowed to see it. The listing now reads the month for `ADMIN` whether or not a person is linked; only `GROUP_LEADER` and `MUSICIAN` need the person, because that is what convokes them and what `takeAttendance` checks. A test pins it.
- Acted on: the listing had no ordering, so two identical reads could answer different orders and make the sheet jump between renders. It is now ordered by `date`.
- Recorded: `GET /users/` fails in two ways, not one (see L15), and the month has no server-side date filter (also L15).

L17 — The `GET /users/` fix, and the retry that proved it:
- The first run of the suite (once the test database came back) failed two pre-existing tests in `UserProfileRouteTest`: the new fixture seeded an unlinked login in the class-wide `@BeforeEach`, while two existing tests insert that same login (unique email) in their own bodies. The fixture now follows the file's convention — the unlinked login is inserted inside the test that needs it — and the suite is green: 365 tests, 0 failures.
- The document is regenerated for the new shape: `/users/` answers `UserProfileResponse[]` and the `User` schema left the document with it.
