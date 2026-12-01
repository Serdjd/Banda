package com.treintaytres.rehearsal.services

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Contract of `V2__person_ensayo.sql`.
 *
 * The migration moves attendance from `"user"` to `person`. Its failure mode is the one
 * that matters: `"user".person_id` is NULLABLE, so a row that cannot be backfilled must
 * abort the run before anything is created or dropped, instead of being dropped silently.
 * The order of the statements is therefore part of the contract, and so is the enum
 * default that keeps `INVITED` as the initial state.
 */
class PersonEnsayoMigrationContractTest {
    private val sql = Files.readString(Path.of("src/main/resources/db/migration/V2__person_ensayo.sql"))

    @Test
    fun `the orphan guard raises before anything is created or dropped`() {
        val guard = sql.indexOf("person_ensayo_orphans")
        val create = sql.indexOf("CREATE TABLE public.person_ensayo")
        val drop = sql.indexOf("DROP TABLE public.user_ensayo")

        assertTrue(guard > 0, "the migration must name the orphan guard")
        assertTrue(guard < create, "the guard must run before the target table is created")
        assertTrue(guard < drop, "the guard must run before user_ensayo is dropped")
        assertTrue(sql.contains("RAISE EXCEPTION"), "the guard must raise instead of skipping rows")
        assertTrue(sql.contains("WHERE u.person_id IS NULL"), "the guard must look for users without a person")
    }

    @Test
    fun `person_ensayo preserves the enum, its default and register_at nullability`() {
        assertTrue(sql.contains("person_id bigint NOT NULL"))
        assertTrue(sql.contains("ensayo_id bigint NOT NULL"))
        assertTrue(sql.contains("attendance public.attendance NOT NULL DEFAULT 'INVITED'::public.attendance"))
        assertTrue(sql.contains("register_at timestamp with time zone,"))
        assertTrue(sql.contains("PRIMARY KEY (person_id, ensayo_id)"))
    }

    @Test
    fun `the backfill carries person, attendance and register_at through user person_id`() {
        assertTrue(sql.contains("SELECT u.person_id, ue.id_ensayo, ue.attendance, ue.register_at"))
        assertTrue(sql.contains("JOIN public.\"user\" u ON u.id = ue.id_user"))
        assertTrue(sql.contains("ON CONFLICT (person_id, ensayo_id) DO NOTHING"))
    }

    @Test
    fun `foreign keys reference person and ensayo`() {
        assertTrue(sql.contains("FOREIGN KEY (person_id) REFERENCES public.person(id)"))
        assertTrue(sql.contains("FOREIGN KEY (ensayo_id) REFERENCES public.ensayo(id)"))
    }

    @Test
    fun `user_ensayo is dropped last, after the backfill was verified`() {
        val backfill = sql.indexOf("INSERT INTO public.person_ensayo")
        val verification = sql.indexOf("person_ensayo_backfill_mismatch")
        val drop = sql.indexOf("DROP TABLE public.user_ensayo")

        assertTrue(backfill > 0, "the migration must backfill")
        assertTrue(verification > backfill, "the backfill must be verified before the source is dropped")
        assertTrue(drop > verification, "user_ensayo must be dropped only after the verification")
        assertTrue(sql.substring(drop).trim().lines().size == 1, "the drop must be the last statement")
    }
}
