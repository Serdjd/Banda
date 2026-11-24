# Item table unification — inventory schema and API
Branch: `feat/inventory-api-integration`, on top of commit `ec8042e`. Delivery: `ask-on-risk`.
Test runner: `sh gradlew test` (toolchain Java 26; local JDK 21 — verify baseline first).

Objective: give `Item` a real base table so history, assignments and tags stop duplicating per subtype, and expose one inventory API instead of two parallel ones.

## Specs

### S1 — One item table with joined subtypes
Predecessor finding (L1): `Item` uses `InheritanceType.TABLE_PER_CLASS`, so `item_history` needs two nullable foreign keys and assignments and tags are duplicated per subtype.
Acceptance: an `item` table holds `id`, `name`, `serial_code`, `category_id`, `status_id`, `location_id` for every inventory item; `item_instrument(id, brand)` and `item_uniform(id, size)` hold only their subtype attributes and share the primary key with `item`. `id` keeps coming from `item_seq`; `serial_code` keeps coming from `serial_code_seq`. `brand` and `size` stay `NOT NULL` in their subtype tables.
Checks: assert the three tables exist with the expected columns and that `brand`/`size` reject NULL through the public API.

### S2 — History references the item once
Acceptance: `item_history` has a single `item_id NOT NULL` foreign key into `item`; `instrument_id` and `uniform_id` no longer exist; existing history rows keep their `action`, `changed_at`, `member_name`, `note` and now resolve to the migrated item. Zero rows are lost (9 rows before the migration in the current database).
Checks: assert no history row has a null `item_id` and that the row count is preserved after migration.

### S3 — One assignment table
Acceptance: `item_assignment(id, item_id, person_id, assigned_at, returned_at, assigned_by_user_id)` replaces `person_instrument` and `person_uniform`. A partial unique index on `item_id WHERE returned_at IS NULL` enforces at most one active assignment per item, for instruments and uniforms alike. Every existing cycle is preserved, including returned ones. The redundant `assigned_by` person column is dropped; `assigned_by_user_id` is the single actor reference.
Checks: public-interface tests cover repeated cycles, one-active-assignment enforcement, return transition, and that a returned item becomes assignable again.

### S4 — One tag table for items
Acceptance: `item_tag(item_id, tag_id)` replaces `instrument_tag` and `uniform_tag` with the shared `tag` catalog. `person_tag` is unchanged.
Checks: assigning the same tag to an instrument and a uniform works and reads back through the item response.

### S5 — Unified inventory API
Acceptance: the inventory read side is reachable through `/items` with an optional `type` filter (`instrument` or `uniform`), and `/items/{id}` returns any item. Creation keeps its per-type contract because required attributes differ (`POST /items/instruments` requires `brand`; `POST /items/uniforms` requires a valid `size`). Update is unified as `PUT /items/{id}`: the request must supply the attribute of the item's real subtype (`brand` for an instrument, `size` for a uniform, validated by the existing regex) and must not supply the other subtype's attribute. Assignment is `PUT /items/assignments` with `{personId, itemId}` and return is `PUT /items/assignments/{personId}/{itemId}/return`. Location, status and history are `PUT /items/{id}/location`, `PUT /items/{id}/status`, `GET /items/{id}/history`. The previous `/instruments` and `/uniforms` operation routes and the previous `/people/instruments|uniforms` routes are removed, not aliased.
Checks: tests assert every route above, the `type` filter, the subtype attribute validation, and that removed routes return 404.

### S6 — Person listing reads one source of truth
Acceptance: `PersonRepository` counts active items from `itemAssignments` instead of summing two collections, and `Person` exposes a single `itemAssignments` collection. `main_instrument` and `jacket` remain as they are in this unit (their removal is a later unit) but must keep compiling against the renamed subtype tables.
Checks: person listing tests keep their current expectations.

### S7 — Migration preserves data and keeps a rollback path
Acceptance: `database/migrations/008_item_unification.sql` is transactional, idempotent on re-run, verifies row counts before committing, and does not drop the previous tables: `instrument`, `uniform`, `person_instrument`, `person_uniform`, `instrument_tag` and `uniform_tag` are renamed with a `legacy_` prefix so a later migration can drop them once the application runs against the new schema. Every migrated row keeps its `id` except assignment rows, whose ids are renumbered by a new sequence.
Checks: a migration-contract test asserts the migration mentions the `legacy_` renames and the count verification; applied verification asserts counts per table before and after.

### S8 — Out of scope in this unit (superseded by S9 below)
Removing `person.main_instrument`/`jacket` (unit 3 of the study), catalog unification (rejected in the study), ID-generation normalization (recorded in `odd/tasks/schema-hygiene.md` S4), and `person.phone NOT NULL`.
Checks: none — scope boundary.

### S9 — Person listing derived from the active assignment
Decision L5: `person.main_instrument` and `person.jacket` are removed. Measured drift before the change: of 6 non-null values, 3 disagreed with reality (two people had a "main instrument" and no active assignment; one had an active uniform assignment and a null jacket).
Acceptance: `PersonRepository` derives the listed instrument and suit from the single active assignment and counts **active** assignments only. The projection aliases `id`, `fullName`, `instrument`, `suit`, `itemsAssigned` are unchanged, so the HTTP contract does not move. Migration 009 records the exact retired values for manual restoration before dropping the columns.
Checks: `PersonRepositoryQueryTest` asserts the native projection, the active-only count and both filters; `InventoryMigrationContractTest` asserts migration 009 is transactional, idempotent and carries the retired data.

### S10 — Legacy tables retired
Decision L6: the six `legacy_*` tables are dropped after the API ran green against the new schema.
Acceptance: migration 010 detaches `item_seq` and `serial_code_seq` ownership before dropping, because both sequences are the live identity source for `item.id` and `item.serial_code`, and fails loudly if either disappears. A logical backup of all 29 rows was generated and **restore-verified** in a scratch schema before execution.
Checks: after applying, the schema has no `legacy_*` table, both sequences survive with their values, `item.serial_code` keeps its `nextval` default and the data counts are unchanged.

## Tasks
- T1 — S1, S2, S3, S4, S7 — done — migration 008: create `item`, `item_instrument`, `item_uniform`, `item_tag`, `item_assignment`; migrate from the six legacy tables; retro-fit `item_history`; rename legacy tables; verify counts. Applied 2026-11-24: verified `item=18 assignment=6 tag=5 history=9`, `item_instrument=12`, `item_uniform=6`, zero items without a subtype row, zero duplicated active assignments, person foreign keys re-pointed to `item_instrument`/`item_uniform`, and all six sources renamed `legacy_*`.
- T2 — S1, S3, S4, S6 — done — JPA: `Item` to `JOINED`, subtype tables renamed, `ItemHistory.item`, `ItemAssignment`, `Item.tags`; delete `PersonInstrument`, `PersonUniform` and their id embeddables; single `itemAssignments` on `Person`. Note: the pessimistic lock moved to a native `SELECT id FROM item WHERE id = :id FOR UPDATE` because `FOR UPDATE` is illegal on the nullable side of the outer join a polymorphic lock generates.
- T3 — S5 — done (delegated) — services and web layer: unified `InventoryOperationsService` operations, `ItemService` unified list/update, `ItemController` replacing `InventoryController` + `InventoryOperationsController`. `compileKotlin` green; deleted routes are absent, not aliased.
- T4 — S1-S6 — done (delegated) — inventory, user and auth tests adapted and extended, including migration-008 contract coverage. One test kept mocking `getAll()` while `listUniforms()` reads `getAllUniforms()`; corrected.
- T5 — S7 — done — applied against the live database, full suite run twice: first run 99 tests / 1 failure (the `getAllUniforms` mock above), second run 99 tests / 0 failures, `BUILD SUCCESSFUL`. Pending follow-up: a later migration must drop the six `legacy_*` tables once the application has run against the new schema.
- T6 — S9 — done (delegated) — migration 009, both columns and their inverse associations removed, three native active-assignment projections. Drift shown to be gone: María José and Carlos no longer list a returned instrument, Camila now lists her assigned jacket, and `itemsAssigned` counts active cycles only.
- T7 — S10 — done — migration 010. First attempt correctly aborted: `item_seq` was owned by `legacy_instrument.id`, so dropping the table would have destroyed the sequence feeding the live `item` table. Ownership detached first, then applied; both sequences survive with their values and no data was lost.


## Log
L1 — User request (verbatim): «revisa el schema de la base de datos, hay muchas cosas que no tienen sentido, como por ejemplo, el historico, va a tener muchísimos null por tener ids de uniforme e instrumento cuando ambos son items y podrían heredar de una tabla item para reducir nulos en otras tablas, luego, hay muchas tablas de tags, grupos y categorias. Revisa el esquema, a ver como podemos corregirlo y presta atención también a los cambios que habría que hacer en código, haz un estudio de los pros y contras de cada cambio y luego vamos viendo por donde empezamos y que cambiamos»
L2 — User selection (verbatim, option description): «Paso 2 con API unificada — Un solo /items/{id}/assign y un solo DTO de asignación. Más limpio y menos código, pero requiere coordinar el cambio con el frontend.»
L3 — Design decision taken while reading the code: `InventoryItemResponse` already carries `itemType` plus nullable `brand`/`size`, so the read model needs no new DTO; the contract change is concentrated in routes and in the update request.
L4 — Evidence while delegating T3/T4: a first test-adaptation worker stalled exploring the suite and wrote nothing; it was relaunched compiler-driven (`compileTestKotlin` errors only, no broad greps) and completed. The full suite runs against the shared live database and mutates it, so migration must be applied before the run and the suite must not run concurrently with schema work.
L5 — User decision (verbatim option label): «Eliminar ambas y derivar del préstamo activo» for `main_instrument` and `jacket`.
L6 — User decision (verbatim option label): «Dropear ahora» for the six `legacy_*` tables.
