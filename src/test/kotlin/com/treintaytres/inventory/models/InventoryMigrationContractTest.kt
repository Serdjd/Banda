package com.treintaytres.inventory.models

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InventoryMigrationContractTest {
    @Test
    fun `manual migration preserves required T1 persistence rules`() {
        val sql = Files.readString(
            Path.of("database/migrations/002_inventory_catalogs_and_history.sql")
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
