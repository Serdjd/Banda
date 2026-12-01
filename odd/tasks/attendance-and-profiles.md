# Attendance and member profiles — porting VDC_Backend into the inventory system
Branch: `feat/attendance-and-profiles`. Delivery: `ask-on-risk`. Test runner: `./gradlew test` (needs a reachable PostgreSQL 18).

Objective: bring band attendance registration and member profiles into this application as a first-class section, reusing the existing `rehearsal` domain instead of porting the legacy `VDC_Backend` schema. Scope is limited to rehearsals, speakers nothing else: no concert/event type axis, no news.

## Specs

### S1 — Flyway versions the schema
User decision (verbatim): «Introducir Flyway con baseline».
Acceptance: `org.springframework.boot:spring-boot-starter-flyway` plus `flyway-database-postgresql` are on the classpath — Spring Boot 4 moved auto-configuration into per-technology modules, so `flyway-core` alone registers nothing; `spring.flyway.baseline-on-migrate=true` and `baseline-version=0`; migrations live in `classpath:db/migration`. The existing database is baselined at 0 and every migration is then applied on top.
Checks: app context starts against a database with no `flyway_schema_history` and creates it; `flyway.info` reports the applied versions.

### S2 — `ddl-auto` stays `validate`
User decision (verbatim): «manten el validate entonces».
Acceptance: `spring.jpa.hibernate.ddl-auto` remains `validate`. Hibernate never creates or alters a table. A migration/entity drift makes the context fail to start.
Checks: `application.yml` still declares `validate`; starting against a deliberately wrong schema fails.

### S3 — Baseline reproduces today's schema
Acceptance: `V1__baseline.sql` recreates all 20 tables, 41 referenced sequences, 4 enums, 28 foreign keys, the 2 partial unique indexes, the `prevent_category_type_change()` function and its trigger, exactly as captured from the production dump (PostgreSQL 18.7, 2026-12-01). A database built from an empty schema passes `ddl-auto: validate`.
Acceptance (idempotence): because the existing database is baselined at 0, `V1` also runs there and must be a no-op. Every object is created with `IF NOT EXISTS` or a guarded `DO` block.
Acceptance (deliberate omissions): two unreferenced sequences, `person_instrument_id_seq` and `person_uniform_id_seq`, belong to the `person_instrument` / `person_uniform` tables retired by `database/migrations/010`, and no entity maps them; they are NOT recreated. Every other sequence is, including `item_seq`, which `Item.kt:31` declares through `@SequenceGenerator` — Hibernate validates sequences at startup.
Checks: apply `V1` on an empty database and diff the resulting schema against the dump; apply `V1` twice and assert the second run is a no-op and that no row is changed.

### S4 — Legacy migrations are kept as history
User decision implied by S1: the eleven files in `database/migrations/` are superseded by the baseline but must not be deleted.
Acceptance: the files move to `database/migrations/legacy/` with a `README.md` explaining they are already applied everywhere and are not re-run. No file content changes.
Checks: directory listing; `git log --follow` shows them as renames, not deletions.

### S5 — Attendance hangs off `person`, not `user`
User decision (verbatim): «Re-keyear a `person`».
Acceptance: table `person_ensayo(person_id, ensayo_id, attendance, register_at)` replaces `user_ensayo`. Existing rows are backfilled through `"user".person_id`. Enum, default and nullability are preserved (`attendance` NOT NULL DEFAULT `INVITED`, `register_at` nullable).
Acceptance (orphans): `"user".person_id` is NULLABLE, so rows in `user_ensayo` whose user has no person cannot be backfilled. They are reported, not silently dropped: the migration raises if such a row exists, and the operator decides.
Checks: backfilled row count equals source row count for users with a person; an orphan user row makes the migration fail with a named error.

### S6 — Convocation is by section
Acceptance: new table `ensayo_group(ensayo_id, group_id)` records which sections a rehearsal convokes. Creating a rehearsal inserts one `person_ensayo` row in `INVITED` for every `person` whose `group_id` is among them. `person` has no `active` column, so there is no such filter: the sections the caller chose are the only criterion. `RehearsalRequestDto.musicianIds` is replaced by `groupIds` — convocation is by section, and `addPersons`/`removePersons` remain the way to add or drop an individual afterwards. `ensayo_group` records what was convoked at creation; a rehearsal that predates the table keeps an empty convocation, because that information never existed and deriving it from the invited persons would fabricate it.
Acceptance: editing a rehearsal (`PUT /rehearsals/{id}`) never rewrites the convocation. The legacy `VDC_Backend` behaviour of wiping every RSVP on save is not reproduced.
Checks: creating a rehearsal over two sections yields exactly the active persons of both, all `INVITED`; editing it leaves the rows and their attendance untouched.

### S7 — Attendance is recorded, not overwritten
Precondition defect (`UserRehearsalServiceImpl.takeAttendance`): today it writes `currentUser().id` into every row instead of the member being marked.
Acceptance: `PUT /rehearsals/{id}/attendance` accepts a list of `{personId, attendance}` and writes each attendance to that person's row only. `ADMIN`, and `GROUP_LEADER` over a section the rehearsal convokes, may mark. A `MUSICIAN` marks only their own row through `PUT /rehearsals/{id}/response`, limited to `CONFIRMED`/`DENIED`.
Checks: marking three members leaves exactly those three rows changed and the actor's row untouched unless the actor is in the list; a musician cannot write another person's row (403).

### S8 — Member profile aggregate
Acceptance: `GET /members/me/profile` returns photo, sections, played instruments with the primary one flagged, and attendance statistics (convoked, confirmed, attended, missed, per year). `GET /members/{id}/profile` returns the same for another member.
Acceptance (visibility, user decision verbatim): «Cada uno ve su propio perfil, group_leader y admin pueden verlos todos». A `MUSICIAN` reading another member's profile gets 403; `ADMIN` and `GROUP_LEADER` may read any.
Checks: three authorization cases; statistics match a hand-computed fixture.

### S9 — Profile photo on local disk with a declared volume
User decision (verbatim): «para el storage, lo que hacía era tener el volumen declarado».
Acceptance: `person.photo_url` is added. Uploads are written under a configurable root (`app.storage.images-root`), never a hardcoded absolute path, with a generated filename — not derived from the member's email or name. Content type and size are validated; non-images are rejected. The Docker deployment declares the volume.
Checks: a PNG upload returns 200 and the file exists under the configured root; a text file upload returns 400; a filename containing `../` cannot escape the root.

### S10 — Primary played instrument
Acceptance: `person_played_instrument_type` gains `is_primary boolean NOT NULL DEFAULT false`. At most one primary per person, enforced by a partial unique index. The first instrument of each existing person is backfilled as primary.
Checks: inserting a second primary for one person fails; backfill leaves exactly one primary per person that has instruments.

### S11 — Explicitly out of scope
- Events other than rehearsals: user decision «Solo ensayos, sin eventos». No `event` table, no rehearsal type axis, no `TYPE` equivalent, no concert lifecycle.
- News / announcements (`NEW` in the legacy system): no reader, no writer, no table.
- Multi-environment datasource routing (`/test`, `/pre` prefixes in the legacy system): not ported; the fallback-to-production behaviour is a defect, and it has no place in this application.
- Pagination, bean validation and a permission catalogue: unchanged from today's conventions.
Checks: none — this spec records scope boundaries.

## Tasks
- T1 — S1, S2, S3, S4 — inline — Flyway wiring, `V1__baseline.sql`, legacy migration archive. Risk: item 1 (schema change on a shared database), item 5 (manual database migration).
- T2 — S5, S7 (attendance recorded, authorization) — `V2__person_ensayo.sql`, backfill, the `takeAttendance` defect, `@PreAuthorize` on rehearsals. Risk: item 1 (irreversible data migration), item 2 (authorization). **Done: `e809ab7`.**
- T2b — S7 (musician self-response) — `PUT /rehearsals/{id}/response`, restricted to `CONFIRMED`/`DENIED` on the caller's own row. Split out of T2 to keep the review slice bounded. Risk: item 2 (authorization).
- T3 — S6 — `V3__ensayo_group.sql` and convocation fan-out. **Done: `e9a0b01`.**
- T4 — S9 — `V4__person_photo.sql`, storage service and validation.
- T5 — S10 — `V5__primary_instrument.sql` and backfill.
- T6 — S8 — profile aggregate, statistics and visibility rules.

## Log
L1 — User request (verbatim): «quiero que analizes las funcionalidades que tiene y saques un informe desglozado de cada una de ellas, para ver cuales vamos a implementar.»
L2 — Context correction (verbatim): «Este como habras visto era un sistema q monté en su día para el registro de asistencia de una banda, hay que implementarlo dentro de la del inventariado como una sección a parte. Los perfiles, también hay que incluirlos. Analiza como podemos integrar esto dentro de lo que ya tenemos.»
L3 — Model decision (verbatim option label): «Rediseño completo desde dominio».
L4 — Scope decisions (verbatim option labels): «Solo ensayos, sin eventos»; «Re-keyear a `person`»; «Introducir Flyway con baseline»; visibility «Cada uno ve su propio perfil, group_leader y admin pueden verlos todos».
L5 — Flyway decision (verbatim): «manten el validate entonces» — Flyway applies the SQL, `ddl-auto` stays `validate`.
L6 — Storage decision (verbatim): «para el storage, lo que hacía era tener el volumen declarado» — local disk with a declared volume.
L7 — Evidence: schema captured from the supplied dump `/Users/sergiodobladomunoz/Downloads/db.dump` (PostgreSQL custom format, 18.7). Extracted with `pg_restore --schema-only`. Findings that shaped T1: `"user".person_id` is NULLABLE with UNIQUE, so S5 needs an orphan policy; the dump carries PG18-only `ALTER COLUMN ... SET (pg_attver=...)` and psql meta-commands that Flyway cannot execute, so `V1` is hand-written; three orphan sequences exist. `database/migrations/001-011` are deltas only — none creates the core tables, which is why the repo could not build a fresh database before this baseline.
L8 — Verification evidence (throws against a disposable PostgreSQL 18 on 127.0.0.1:55432, never the configured database): `V1` applied on an empty schema producing 20 tables, 28 FKs, 20 PKs, 12 UNIQUEs, 2 CHECKs, 4 enums and 2 partial unique indexes; a second run was a clean no-op, so it stays safe on the baselined database. `ddl-auto: validate` then failed with `missing sequence [item_seq]`. Cause: `Item.kt:31` maps `@SequenceGenerator(sequenceName = "item_seq")` and Hibernate validates sequences — the opposite of what L7 assumed. S3 corrected: `item_seq` is required; only the two `person_*` sequences of the tables retired by migration 010 are omitted. Legacy migration `006_item_sequence_alignment.sql` had already hit this exact error, which corroborates the fix.
L9 — Verification evidence, second round. Two further defects found, both fixed before the commit. (a) `flyway-core` on the classpath was not enough: Spring Boot 4 moved auto-configuration into per-technology modules, so no `flyway_schema_history` was ever created and the migrations would have silently never run in production — a failure that looks like success. Replaced with `org.springframework.boot:spring-boot-starter-flyway`. Both scenarios then proved correct: a schema that already has the objects but no history gets a `<< Flyway Baseline >>` row at version 0 followed by `V1` as a no-op (the production case); an empty schema gets `V1` alone. (b) Archiving the legacy migrations broke six `*MigrationContractTest` cases that read those files by literal path; their paths now point at `legacy/`. Full suite after both fixes: 156 tests, 0 failures. Hibernate does not validate constraint names, indexes beyond the mapped schema, triggers, functions or the two omitted sequences, so those remain proved only by the object counts and the dump comparison, not by `validate`.
L10 — T1 delivered in commit `799d500`, 508 authored changed lines: Flyway starter wiring, the `V1` baseline, the legacy archive and the six test path corrections. That is over the ~400-line review slice on its own, so it stays one self-contained commit instead of being split; the delivery shape is a decision for publishing time. T2 builds on this baseline and starts the next slice.
L11 — T2 delivered in commit `e809ab7`. Independent verification, not the worker's word: re-ran the suite myself (`173 tests, 0 failures, 0 skipped`, 54 classes) and read `V2__person_ensayo.sql` end to end to confirm both guards run before any destructive statement. The worker also found and fixed a pre-existing projection defect the re-key exposed — `findUsersByRehearsalId` selected `(id, attendance, name, registerAt)` into a constructor declared `(id, name, attendance, registerAt)`, so attendance was being returned as the member's name.
L12 — Slice boundary: T1 + T2 total 1670 authored changed lines across two commits, far past the ~400-line review slice. They stay two self-contained units (schema baseline; attendance re-key), each reviewable on its own and each carrying its own migration and tests. Nothing has been pushed; the delivery shape is a decision for publishing time. Two things are knowingly unproven after T2: `RehearsalServiceImpl.save` and `addPersons`/`removePersons` compile and mirror the tested row construction but have no runtime test, and `GROUP_LEADER` authorization is role-level only until S6/T3 supplies `ensayo_group` to scope it to a section.
L13 — Applied to the real database at `192.168.0.253` (user decision, verbatim: «prosigue y usa la base de datos»). Inspection before any write showed the database holds mock data only: 2 users, both `ADMIN` and neither linked to a person; 8 persons; 1 rehearsal; and a single `user_ensayo` row — which was itself an orphan, because user 2 had `person_id IS NULL`, so the V2 guard would have aborted exactly as designed. User decision (verbatim): «crea una persona inventada, si los datos de la base de datos actualmente son solo de mock». Person 17 `Sergio Blado Muñoz` was created and linked to user 2 rather than dropping the attendance row. A full `pg_dump` in custom format (54K, 20 tables) was taken before any write. Flyway then applied `<< Flyway Baseline >>` version 0, `V1` (no-op) and `V2`, all with `success = true`; the single attendance row now lives in `person_ensayo` as `(17, 10, INVITED, NULL)` with its original values, `user_ensayo` is dropped, `person_ensayo` carries its composite primary key and both foreign keys, and the context loads with `ddl-auto: validate`. User 4 still has no person; it blocks nothing because it has no attendance rows. Observation, not acted on: `person` 1 and 3 are the same person duplicated (identical name and phone).
L14 — User decision before T3 (verbatim): «sigue con t3 y completa todo lo que te haga falta de la base de datos, te lo vuelvo a repetir, son todo datos de pruebas». The real database is treated as disposable test data from here on: migrations, seeds and test runs may write to it freely. Two design corrections made while specifying T3: `person` has no `active` column (S6 said "active person"), and the convocation input replaces `musicianIds` with `groupIds` instead of adding a second way to invite people, because `addPersons` already covers individual additions and a duplicate path is a second thing to keep consistent.
L15 — T3 delivered in commit `e9a0b01`. Independent verification, not the worker's word: `flyway_schema_history` holds versions 0-3 with `success = true`; `ensayo_group` carries its composite primary key and both foreign keys with zero rows (no backfill, as decided); `person_ensayo` still holds `(17, 10, INVITED, NULL)`; no fixture data persisted (`groups=4 persons=9 ensayos=1 users=2`, unchanged); `V1`, `V2` and `application.yml` untouched; suite `185 tests / 0 failures / 0 skipped` across 57 classes. Convocation now takes `groupIds`: the union of the requested sections' people is convoked once each as `INVITED`, an unknown section aborts with `Group with id N not found` before anything is written, and `addPersons`/`removePersons` stay the per-person route. Two gaps remain: there is no HTTP-level test of the 404 for an unknown section (the service message and the existing `GlobalExceptionHandler` mapping are asserted instead), and S6's `PUT /rehearsals/{id}` does not exist in this codebase, so "never rewrites the convocation" is pinned for `addPersons` and `delete` rather than for an endpoint that was never there. A pre-existing defect outside T3 was found and deliberately not fixed: `RehearsalServiceImpl.delete` on a rehearsal created in the same persistence context fails at flush with a transient-reference error; the real request flow works and is pinned.
L16 — Slice boundary after T3: 2221 authored changed lines across five commits. Each commit is self-contained (baseline; attendance re-key; convocation) with its own migration, tests and evidence, but the series is far past the ~400-line review slice and the delivery shape must be chosen at publishing time — chained PRs, one per migration, is the natural cut.
