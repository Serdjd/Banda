package com.treintaytres.inventory.models

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InventoryMigrationContractTest {
    @Test
    fun `item unification migration is transactional preserves history and retains legacy sources`() {
        val sql = Files.readString(Path.of("database/migrations/legacy/008_item_unification.sql"))

        assertTrue(sql.contains("BEGIN;"))
        assertTrue(sql.contains("COMMIT;"))
        assertTrue(sql.contains("ALTER TABLE item_history ADD COLUMN IF NOT EXISTS item_id BIGINT"))
        assertTrue(sql.contains("SET item_id = COALESCE(instrument_id, uniform_id)"))
        assertTrue(sql.contains("ALTER TABLE item_history ALTER COLUMN item_id SET NOT NULL"))
        assertTrue(sql.contains("item_history_item_fk FOREIGN KEY (item_id) REFERENCES item (id)"))
        assertTrue(sql.contains("item copy mismatch"))
        assertTrue(sql.contains("assignment copy mismatch"))
        assertTrue(sql.contains("item_tag copy mismatch"))
        assertTrue(sql.contains("SELECT count(*) INTO history_rows FROM item_history"))
        listOf(
            "legacy_instrument",
            "legacy_uniform",
            "legacy_person_instrument",
            "legacy_person_uniform",
            "legacy_instrument_tag",
            "legacy_uniform_tag"
        ).forEach { legacyName -> assertTrue(sql.contains(legacyName)) }
        assertTrue(sql.contains("ALTER TABLE public.%I RENAME TO %I"))
        assertFalse(Regex("""DROP\s+TABLE""", RegexOption.IGNORE_CASE).containsMatchIn(sql))
    }

    @Test
    fun `person projection migration is reversible transactional and idempotent`() {
        val sql = Files.readString(Path.of("database/migrations/legacy/009_person_active_item_projection.sql"))

        assertTrue(sql.contains("BEGIN;"))
        assertTrue(sql.contains("COMMIT;"))
        assertTrue(sql.contains("DROP CONSTRAINT IF EXISTS person_main_instrument_fk"))
        assertTrue(sql.contains("DROP CONSTRAINT IF EXISTS person_jacket_fk"))
        assertTrue(sql.contains("DROP COLUMN IF EXISTS main_instrument"))
        assertTrue(sql.contains("DROP COLUMN IF EXISTS jacket"))
        assertTrue(sql.contains("ALTER TABLE person ADD COLUMN main_instrument BIGINT REFERENCES item_instrument(id)"))
        assertTrue(sql.contains("ALTER TABLE person ADD COLUMN jacket BIGINT REFERENCES item_uniform(id)"))
        listOf(
            "Ana Sofía Ramírez = Clarinete",
            "Diego Salazar = Redoblante",
            "María José Herrera = Saxo tenor",
            "Carlos Mendoza = Trompeta",
            "Luis Fernando Ortega = Trombón de varas",
            "Ana Sofía Ramírez = Camisa blanca (size M)"
        ).forEach { retiredValue -> assertTrue(sql.contains(retiredValue)) }
    }

    @Test
    fun `manual migration preserves required T1 persistence rules`() {
        val sql = Files.readString(
            Path.of("database/migrations/legacy/002_inventory_catalogs_and_history.sql")
        )

        assertTrue(sql.contains("ALTER TABLE public.category ALTER COLUMN id TYPE BIGINT"))
        assertTrue(sql.contains("CREATE UNIQUE INDEX IF NOT EXISTS category_code_uq"))
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.location"))
        assertFalse(Regex("""INSERT\s+INTO\s+public\.location""", RegexOption.IGNORE_CASE).containsMatchIn(sql))
        assertTrue(sql.contains("VALUES ('AVAILABLE', TRUE), ('ASSIGNED', TRUE)"))
        assertTrue(sql.contains("ADD COLUMN IF NOT EXISTS active BOOLEAN NOT NULL DEFAULT TRUE"))
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.tag"))
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.played_instrument_type"))
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS public.person_played_instrument_type"))
        assertTrue(sql.contains("person_instrument_one_active_item_uq"))
        assertTrue(sql.contains("person_uniform_one_active_item_uq"))
        assertTrue(sql.contains("'ASSIGNED', 'UNASSIGNED', 'LOCATION_CHANGED', 'STATUS_CHANGED'"))
        assertTrue(sql.contains("ALTER COLUMN size TYPE VARCHAR(16)"))
        assertTrue(sql.contains("CREATE SEQUENCE IF NOT EXISTS public.serial_code_seq"))
        assertTrue(sql.contains("Category type is immutable"))
    }
}
