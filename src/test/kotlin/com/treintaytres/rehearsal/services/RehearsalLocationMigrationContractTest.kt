package com.treintaytres.rehearsal.services

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Contract of `V6__rehearsal_location.sql` (S1, S2).
 *
 * Three properties matter and schema validation cannot check any of them: the venue catalog is a
 * table of its own, `ensayo` points at it through a guarded foreign key, and the legacy
 * `ensayo.location point` column is kept and only made nullable — its data is real, and a point
 * has no name, so no venue can be derived from it.
 */
class RehearsalLocationMigrationContractTest {
    private val sql = Files.readString(Path.of("src/main/resources/db/migration/V6__rehearsal_location.sql"))

    @Test
    fun `the venue catalog is a table of its own, with a name and an optional point`() {
        assertTrue(sql.contains("CREATE TABLE public.rehearsal_location ("), "the migration must create the table")
        assertTrue(sql.contains("name character varying(255) NOT NULL"))
        assertTrue(sql.contains("point point,"), "the point is optional: a venue known by name is still a venue")
        assertTrue(sql.contains("active boolean NOT NULL DEFAULT true"))
        assertTrue(sql.contains("CONSTRAINT rehearsal_location_name_key UNIQUE (name)"), "a name is one venue")
    }

    @Test
    fun `the item location catalog is not touched`() {
        assertFalse(
            Regex("""ALTER\s+TABLE\s+public\.location""", RegexOption.IGNORE_CASE).containsMatchIn(sql),
            "the item catalog must keep its schema"
        )
        assertFalse(
            Regex("""INSERT\s+INTO\s+public\.location""", RegexOption.IGNORE_CASE).containsMatchIn(sql),
            "and its rows must not be mixed with rehearsal venues"
        )
        assertFalse(sql.contains("public.item"), "nothing in the item flow is part of this migration")
    }

    @Test
    fun `ensayo references the venue through a guarded foreign key`() {
        assertTrue(sql.contains("ALTER TABLE public.ensayo ADD COLUMN location_id bigint"))
        assertTrue(sql.contains("FOREIGN KEY (location_id) REFERENCES public.rehearsal_location(id)"))
        assertTrue(sql.contains("pg_constraint"), "the foreign key is added with the guarded pattern V1 uses")
    }

    @Test
    fun `the legacy point column is kept and only made nullable`() {
        assertTrue(sql.contains("ALTER TABLE public.ensayo ALTER COLUMN location DROP NOT NULL"))
        assertFalse(
            Regex("""DROP\s+COLUMN""", RegexOption.IGNORE_CASE).containsMatchIn(sql),
            "the stored coordinates are real data and are not this migration's to destroy"
        )
        assertFalse(sql.contains("INSERT"), "no venue is fabricated from a point that has no name")
        assertTrue(sql.contains("no name"), "the deliberate omission must be explained in the header")
    }
}
