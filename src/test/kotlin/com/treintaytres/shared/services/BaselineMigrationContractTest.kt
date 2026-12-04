package com.treintaytres.shared.services

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Contract of `V1__baseline.sql`.
 *
 * Three properties of the baseline are invisible to `ddl-auto: validate` and to a green
 * test run, so they are pinned here against the file itself:
 *
 * - the file is published, so it must not carry the path it was captured from;
 * - it runs on the application connection, so no session setting may survive it;
 * - it is a no-op on a database that already has the tables, so the keys, unique
 *   constraints, check constraints and defaults it declares must be verified, not assumed.
 */
class BaselineMigrationContractTest {
    private val sql = Files.readString(Path.of("src/main/resources/db/migration/V1__baseline.sql"))

    private val verification = sql.substringAfter("Verification of keys, unique constraints", "")

    @Test
    fun `the baseline states its provenance without naming a path or a user`() {
        assertFalse(sql.contains("/Users/"), "the baseline must not embed the path it was captured from")
        assertFalse(sql.contains("Downloads"), "no client-specific directory belongs in a published migration")
        assertFalse(sql.contains("/home/"), "no other home directory either")
        assertFalse(sql.contains("C:\\Users"), "no Windows profile path either")

        assertTrue(sql.contains("2026-12-01"), "the capture date must stay, it is what makes the baseline auditable")
        assertTrue(sql.contains("PostgreSQL 18.7"), "the server version the schema was captured from must stay")
        assertTrue(sql.contains("pg_dump custom format"), "the origin and the extraction must stay")
        assertTrue(sql.contains("pg_restore --schema-only"), "how the schema was extracted must stay")
    }

    @Test
    fun `no session setting outlives the migration transaction`() {
        val executed = sql.lines().map { it.trim() }.filter { it.startsWith("SET ") }

        assertTrue(executed.isNotEmpty(), "the baseline still needs a statement timeout for its catalog scan")
        executed.forEach { statement ->
            assertTrue(
                statement.startsWith("SET LOCAL "),
                "a plain SET leaks into the connection pool that later runs application queries: $statement",
            )
        }
        assertTrue(sql.contains("SET LOCAL statement_timeout = 0;"), "the slow-statement guard must stay scoped")

        // pg_dump's preamble, dropped on purpose: each one is either already the server or
        // connection default or has no job in a hand-written baseline.
        assertFalse(executed.any { it.contains("client_encoding") }, "the connection already negotiates UTF8")
        assertFalse(executed.any { it.contains("standard_conforming_strings") }, "on by default since PostgreSQL 9.1")
        assertFalse(executed.any { it.contains("check_function_bodies") }, "the only function refers to NEW and OLD")
        assertFalse(executed.any { it.contains("client_min_messages") }, "suppression of dump notices is not wanted here")
    }

    @Test
    fun `the baseline verifies the keys it can no longer create`() {
        assertTrue(verification.isNotEmpty(), "the file must end with a verification step")

        assertTrue(
            sql.indexOf("V1_baseline_schema_gap") > sql.indexOf("FOREIGN KEY (created_by) REFERENCES public.\"user\"(id)"),
            "verification must run after every object it checks has had its chance to be created",
        )
        assertTrue(sql.contains("ERRCODE = 'BNDA4'"), "the guard must raise a named SQLSTATE like the V2/V5 guards")
        assertTrue(verification.contains("RAISE EXCEPTION"), "a missing object must fail loudly")
        assertTrue(verification.contains("pg_constraint"), "keys and checks are read from pg_constraint")
        assertTrue(verification.contains("pg_attrdef"), "defaults are read from pg_attrdef")
        assertTrue(verification.contains("attidentity"), "identity columns carry no pg_attrdef row")

        // One primary key per table, plus the unique and check constraints S3 counts.
        assertEquals(20, "'p', '".toRegex().findAll(verification).count(), "every one of the 20 tables needs its key verified")
        assertEquals(12, "'u', '".toRegex().findAll(verification).count(), "12 unique constraints")
        assertEquals(2, "'c', ".toRegex().findAll(verification).count(), "2 check constraints")
    }

    @Test
    fun `the verification reports the gap instead of repairing it`() {
        assertFalse(
            verification.contains("ALTER TABLE"),
            "adding a constraint to a table that may hold bad data is a human decision, not a migration step",
        )
        assertFalse(verification.contains("ADD CONSTRAINT"), "the guard verifies, it does not repair")
    }

    @Test
    fun `the baseline stays re-runnable on a database that already has the schema`() {
        val creates = sql.lines().map { it.trim() }.filter { it.startsWith("CREATE TABLE ") || it.startsWith("CREATE SEQUENCE ") }
        assertTrue(creates.isNotEmpty())
        creates.forEach { statement ->
            assertTrue(statement.contains("IF NOT EXISTS"), "the existing database is baselined at 0, so this must be a no-op: $statement")
        }
    }
}
