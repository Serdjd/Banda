package com.treintaytres.rehearsal.services

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Contract of `V3__ensayo_group.sql`.
 *
 * The table records which sections a rehearsal was convoked over. Two properties matter and
 * schema validation cannot check either: the key is (rehearsal, section), and the migration
 * backfills nothing. Deriving a convocation for a pre-existing rehearsal from its attendance
 * rows would report as history a decision nobody made.
 */
class EnsayoGroupMigrationContractTest {
    private val sql = Files.readString(Path.of("src/main/resources/db/migration/V3__ensayo_group.sql"))

    @Test
    fun `the convocation is keyed by rehearsal and section`() {
        assertTrue(sql.contains("CREATE TABLE public.ensayo_group ("), "the migration must create the table")
        assertTrue(sql.contains("ensayo_id bigint NOT NULL"))
        assertTrue(sql.contains("group_id bigint NOT NULL"))
        assertTrue(sql.contains("PRIMARY KEY (ensayo_id, group_id)"), "a section is convoked once per rehearsal")
    }

    @Test
    fun `foreign keys reference ensayo and group`() {
        assertTrue(sql.contains("FOREIGN KEY (ensayo_id) REFERENCES public.ensayo(id)"))
        assertTrue(sql.contains("FOREIGN KEY (group_id) REFERENCES public.\"group\"(id)"))
        assertTrue(sql.contains("pg_constraint"), "foreign keys are added with the guarded pattern V1 uses")
    }

    @Test
    fun `nothing is backfilled for rehearsals that predate the table`() {
        assertFalse(sql.contains("INSERT"), "a pre-existing rehearsal must keep an empty convocation")
        assertTrue(sql.contains("No backfill"), "the deliberate omission must be explained in the header")
    }
}
