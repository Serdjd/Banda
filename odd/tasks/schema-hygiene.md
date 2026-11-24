# Schema hygiene — inventory database cleanup
Branch: `feat/inventory-api-integration`. Delivery: `ask-on-risk`. Test runner: `./gradlew test` (toolchain Java 26; local JDK is 21).

Objective: remove the reversible schema debris found in the database audit without changing application contracts, persisted data, or entity mappings.

## Specs

### S1 — Duplicate uniqueness enforcement on `category.code` removed
Audit finding: `pg_indexes` reports two identical unique indexes over `category(code)`. `category_code_unique` is a real UNIQUE constraint; `category_code_uq` is an index with no backing constraint.
Acceptance: exactly one uniqueness enforcement on `category.code` remains, and it is a constraint. Re-creating a second category with an existing code still fails.
Checks: query `pg_constraint`/`pg_indexes` after the migration; assert one unique constraint on `code` and no standalone duplicate index.

### S2 — Legacy foreign keys validated
Audit finding: `ensayo.created_by`, `token.created_by`, `token.id_user` and `user_ensayo.id_ensayo` were created `NOT VALID`.
Precondition verified 2026-11-24: zero orphan rows for all four.
Acceptance: all four report `convalidated = true`; no row is deleted, updated or rejected.
Checks: `pg_constraint` query asserts zero `NOT VALID` foreign keys in `public`.

### S3 — Orphan enum type dropped
Audit finding: enum `status` (`AVAILABLE,ASSIGNED,MAINTENANCE`) has zero column, function and cast dependencies; `item_status` replaced it as a configurable catalog with `is_protected`.
Acceptance: type `status` no longer exists; `item_status`, `attendance`, `role`, `state` and `item_category_type` are untouched.
Checks: `pg_type` query asserts absence of `status`; `item_status` still returns its 3 rows.

### S4 — Explicitly out of scope in this unit
- `person.phone NOT NULL`: rejected in this unit because `PersonService.kt:46,75` and `PersonCreationDto.phone` (`dtos/model.kt:41`) intentionally allowed creating a person without a phone. **Resolved afterwards** by user decision (`phone_not_null`): migration 011 makes the column `NOT NULL` plus `CHECK (btrim(phone) <> '')`, the request field is required, and the service validates it on creation and update.
- ID generation inconsistency (JPA `IDENTITY` over columns defaulting to `nextval`): verified working today; converting it would touch 8 entities across `auth`, `user` and `inventory` with no observable gain.
- `item` table, unified assignments, unified tags, `main_instrument`/`jacket`: tracked as separate, larger units.
Checks: none — this spec records scope boundaries.

## Tasks
- T1 — S1, S2, S3 — inline — migration `database/migrations/007_schema_hygiene.sql`, applied and verified; no code change required. Risk: item 1 (schema change on a shared database), item 5 (manual database migration).

## Log
L1 — User request (verbatim): «revisa el schema de la base de datos, hay muchas cosas que no tienen sentido, como por ejemplo, el historico, va a tener muchísimos null por tener ids de uniforme e instrumento cuando ambos son items y podrían heredar de una tabla item para reducir nulos en otras tablas, luego, hay muchas tablas de tags, grupos y categorias. Revisa el esquema, a ver como podemos corregirlo y presta atención también a los cambios que habría que hacer en código, haz un estudio de los pros y contras de cada cambio y luego vamos viendo por donde empezamos y que cambiamos»
L2 — User selection (verbatim, option description): «Paso 1: limpieza de bajo riesgo — Índice duplicado, enum huérfano, FKs NOT VALID, unificar generación de ids, phone NOT NULL. Sin cambios de contrato ni migración de datos.»
L3 — Evidence from the audit narrowing L2's scope: `phone` has an admin creation path that omits it, and the ID-generation mismatch is a working mapping lie rather than a live defect; both were moved to S4 instead of being changed.
L4 — User decision (verbatim option label): «Teléfono obligatorio en todos los altas» — the phone becomes mandatory in every creation path, not only in invitation registration.
