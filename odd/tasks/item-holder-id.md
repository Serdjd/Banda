# Active holder id on the inventory item response
Branch: `feat/item-holder-id` (from `master` `e4bf3a2`). Delivery: `ask-on-risk`. Test runner: `./gradlew test` (toolchain Java 26; needs a reachable PostgreSQL plus `SPRING_DATASOURCE_URL/USERNAME/PASSWORD` and a Base64 `SPRING_SECURITY_JWT_SECRET_KEY` of at least 64 bytes).

Objective: expose the id of the person holding an item through an active assignment in the item response, so the client can return an item and compute a member's holdings without matching display names. This is the backend part of S6 of `vdc_react`'s `odd/tasks/front-qol-8-15.md`; the frontend half remains in that repository.

## Specs

### S1 — `InventoryItemResponse` carries the active holder id
Acceptance: `InventoryItemResponse` in `src/main/kotlin/com/treintaytres/inventory/dtos/response.kt` has `assignedToId: Long? = null`, serialized as `assignedToId`. Its value is the `person.id` of the item's active assignment (`returned_at IS NULL`), or null when the item is free. It comes from the same active-assignment lookup that already produces `assignedTo` and `assignedAt` (`ItemService.getAssignedData`), so every response built through `toInventoryResponse` carries it consistently: list `GET /items`, detail `GET /items/{id}`, create/update responses, and the location/status routes that reuse the item read. Existing `assignedTo`, `assignedAt`, assignment history and return behaviour are unchanged. `docs/api/auth-openapi.yaml` declares the nullable integer `int64` property next to `assignedTo` in `InventoryItemResponse`, following the `locationId`/`location` and `statusId`/`status` pair style.

### S2 — Tests cover held, free and returned items
Acceptance: `src/test/kotlin/com/treintaytres/inventory/controllers/ItemHolderEndpointTest.kt` (`@SpringBootTest @Transactional`, standalone MockMvc, raw `JdbcTemplate` fixtures) asserts:
- an item with an active assignment answers `assignedToId` equal to that person id on list, detail and update, while `assignedTo` and `assignedAt` keep their values;
- a free item answers `assignedToId` null (property present) on list, detail and creation;
- after `PUT /items/assignments/{personId}/{itemId}/return`, the same item answers `assignedToId` null (and no holder name or instant) on detail and list.

### S3 — Out of scope
- The `vdc_react` frontend changes (return by id, member holdings by id, hiding return without `assignedToId`) belong to T3 of `front-qol-8-15`.
- `AssignmentResponse`, item history and `ItemsOverviewResponse` shapes are unchanged; only the active-assignment helper now also yields the holder id.
- No schema migration is needed.

## Tasks
- T1 — S1, S2 — worker — `ItemService.kt`, `dtos/response.kt`, `docs/api/auth-openapi.yaml`, new `ItemHolderEndpointTest.kt`. Risk: additive item-response contract consumed by the frontend.
- Documentation — S1, S2, S3 — this file.

## Log
L1 — Owner request (verbatim): «implementa del 8 al 15», covering items 8–15 of the front quality-of-life survey. Item 13 (return must not depend on matching the holder name) carries the owner's decision «Backend + front»: add the active holder id to the Banda item so returning is reliable and member holdings are computed by id. Backend facts at the start of the slice: `InventoryItemResponse` only exposed `assignedTo` (name) and `assignedAt` (`docs/api/auth-openapi.yaml:3565-3578`), returning requires `PUT /items/assignments/{personId}/{itemId}/return`, and the frontend matched holders by name (`people.ts:68-75`).

L2 — Contract evidence: `assignedToId` is read from `item.assignments.firstOrNull { it.returnedAt == null }` in `ItemService.getAssignedData`; the same helper feeds `toOverviewResponse` and `toInventoryResponse`, so the overview shape is untouched and the item response always carries the nullable field. `docs/api/auth-openapi.yaml` adds `assignedToId` with `type: [integer, "null"]` and `format: int64` immediately before `assignedTo`; the property is not added to `required` because it is nullable: it is always serialized, with value null when the item is free.

L3 — Verification evidence (2026-12-19), against a throwaway PostgreSQL 17 container on the LAN host published loopback-only and bridged to `127.0.0.1:55432`:
- RED before the change: `./gradlew test --tests 'com.treintaytres.inventory.controllers.ItemHolderEndpointTest'` ran 3 tests, 3 failed (two `NullPointerException` reading the absent `assignedToId` field, one assertion that the property exists on a free item), so the tests fail for the missing field and not for the fixture.
- GREEN after the change: the same focused command ran 3 tests, 0 failures.
- Full suite: `./gradlew test` ran 442 tests, 0 failures, 0 errors, 0 skipped across 101 classes (439 baseline + 3 new), after seeding a `"group"` row with id 1 in the throwaway database only, as the pre-existing `AuthTokenExpiryUnitTest` expects that row (`person_group__fk`). No production database or existing `banda-db` container was touched; the throwaway container and its tunnel were removed after the run.
