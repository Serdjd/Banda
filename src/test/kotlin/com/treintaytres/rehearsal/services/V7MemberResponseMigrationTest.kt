package com.treintaytres.rehearsal.services

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Transactional

/**
 * Contract of `V7__member_response.sql` (S8, S9).
 *
 * Splitting one column into two is only migratable if the old column still knows which of the
 * five values each row carried, so the checks are made in three ways:
 *
 * 1. **Static**: the file creates both enum types guarded, renames the old column instead of
 *    dropping it, adds `response` and `attendance` with their defaults, and destroys nothing.
 * 2. **Behavioural on a scratch schema**: the file is executed, statement by statement, against
 *    a `person_ensayo` shaped like the old one and seeded with one row per old value. Every row
 *    must come back with the mapped pair, keep its identity, and keep its value in
 *    `attendance_legacy`. PostgreSQL DDL is transactional, so the scratch schema disappears with
 *    the transaction and never touches the real `public` rows.
 * 3. **Behavioural on the real schema**: after Flyway applied V7, `person_ensayo` holds the two
 *    columns with their types and defaults, and the legacy one is nullable.
 *
 * The mapping is the owner's answer to the migration question (L9): `CONFIRMED` and `DENIED`
 * were answers, `ATTENDED` and `MISSES` were the organiser's marks. The old column lost the
 * answer when a mark was written, so a marked row gets `response = INVITED` — "no answer
 * recorded" is the truth — and no `CONFIRMED` is fabricated.
 */
@SpringBootTest
@Transactional
class V7MemberResponseMigrationTest {

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private val script: String
        get() = Files.readString(Path.of("src/main/resources/db/migration/V7__member_response.sql"))

    @BeforeEach
    fun legacyState() {
        jdbc.execute("CREATE SCHEMA \"$SCRATCH\"")
        jdbc.execute(
            "CREATE TYPE \"$SCRATCH\".attendance AS ENUM ('INVITED', 'CONFIRMED', 'ATTENDED', 'MISSES', 'DENIED')"
        )
        jdbc.execute(
            """
            CREATE TABLE "$SCRATCH".person_ensayo (
                person_id bigint NOT NULL,
                ensayo_id bigint NOT NULL,
                attendance "$SCRATCH".attendance NOT NULL DEFAULT 'INVITED'::"$SCRATCH".attendance,
                register_at timestamp with time zone,
                CONSTRAINT person_ensayo_pkey PRIMARY KEY (person_id, ensayo_id)
            )
            """.trimIndent()
        )
        LEGACY_VALUES.forEachIndexed { index, (personId, value) ->
            jdbc.update(
                "INSERT INTO \"$SCRATCH\".person_ensayo (person_id, ensayo_id, attendance, register_at) " +
                    "VALUES (?, ?, CAST(? AS \"$SCRATCH\".attendance), now())",
                personId, REHEARSAL_ID, value
            )
        }
    }

    @Test
    fun `the migration creates and renames instead of destroying`() {
        assertTrue(script.contains("CREATE TYPE public.member_response AS ENUM ('INVITED', 'CONFIRMED', 'DENIED')"))
        assertTrue(
            script.contains("CREATE TYPE public.attendance_mark AS ENUM ('PENDING', 'ATTENDED', 'MISSES')")
        )
        assertTrue(
            script.contains("EXCEPTION WHEN duplicate_object THEN NULL"), "both types are created guarded, as V1 does"
        )
        assertTrue(
            script.contains("RENAME COLUMN attendance TO attendance_legacy"),
            "the old column is renamed, never dropped: its values are the only record of what happened"
        )
        assertTrue(script.contains("ALTER COLUMN attendance_legacy DROP NOT NULL"), "the old column stops being required")
        assertTrue(
            script.contains("ADD COLUMN IF NOT EXISTS response public.member_response NOT NULL DEFAULT 'INVITED'::public.member_response")
        )
        assertTrue(
            script.contains("ADD COLUMN IF NOT EXISTS attendance public.attendance_mark NOT NULL DEFAULT 'PENDING'::public.attendance_mark")
        )
        assertFalse(
            Regex("""DROP\s+COLUMN""", RegexOption.IGNORE_CASE).containsMatchIn(script),
            "no column is destroyed"
        )
        assertFalse(
            Regex("""DROP\s+TYPE""", RegexOption.IGNORE_CASE).containsMatchIn(script),
            "the old enum type is still the type of attendance_legacy"
        )
    }

    @Test
    fun `the old column's five values come back as the mapped pair`() {
        migrate()

        assertEquals(EXPECTED_PAIRS, storedPairs())
    }

    @Test
    fun `every row keeps its identity and its legacy value`() {
        val identitiesBefore = jdbc.query(
            "SELECT person_id, ensayo_id FROM \"$SCRATCH\".person_ensayo ORDER BY person_id",
            { rs, _ -> rs.getLong("person_id") to rs.getLong("ensayo_id") }
        ).toSet()
        assertEquals(5, identitiesBefore.size, "the fixture must seed one row per old value")

        migrate()

        val identitiesAfter = jdbc.query(
            "SELECT person_id, ensayo_id FROM \"$SCRATCH\".person_ensayo ORDER BY person_id",
            { rs, _ -> rs.getLong("person_id") to rs.getLong("ensayo_id") }
        ).toSet()
        assertEquals(identitiesBefore, identitiesAfter, "a migration that moved the facts must not move the rows")

        assertEquals(
            LEGACY_VALUES.associate { (personId, value) -> personId to value },
            jdbc.query(
                "SELECT person_id, attendance_legacy::text FROM \"$SCRATCH\".person_ensayo ORDER BY person_id",
                { rs, _ -> rs.getLong("person_id") to rs.getString("attendance_legacy") }
            ).toMap(),
            "the legacy column keeps the value it had"
        )
        assertEquals(
            "YES",
            jdbc.queryForObject(
                "SELECT is_nullable FROM information_schema.columns " +
                    "WHERE table_schema = ? AND table_name = 'person_ensayo' AND column_name = 'attendance_legacy'",
                String::class.java,
                SCRATCH
            ),
            "attendance_legacy is nullable after the migration"
        )
    }

    @Test
    fun `the two new columns are required and default to no answer and no mark`() {
        migrate()

        val columns = jdbc.query(
            "SELECT column_name, is_nullable, column_default FROM information_schema.columns " +
                "WHERE table_schema = ? AND table_name = 'person_ensayo' AND column_name IN ('response', 'attendance')",
            { rs, _ -> Triple(rs.getString("column_name"), rs.getString("is_nullable"), rs.getString("column_default")) },
            SCRATCH
        ).associateBy { it.first }

        assertEquals("NO", columns.getValue("response").second)
        assertEquals("NO", columns.getValue("attendance").second)
        assertTrue(
            columns.getValue("response").third.contains("'INVITED'"),
            "an added row nobody answered still says so: ${columns.getValue("response").third}"
        )
        assertTrue(
            columns.getValue("attendance").third.contains("'PENDING'"),
            "an added row the leader has not marked is PENDING: ${columns.getValue("attendance").third}"
        )
    }

    @Test
    fun `the real schema carries the two types, the two columns and the kept legacy column`() {
        val columns = jdbc.query(
            "SELECT column_name, data_type, udt_name, is_nullable FROM information_schema.columns " +
                "WHERE table_schema = 'public' AND table_name = 'person_ensayo'",
            { rs, _ ->
                Column(rs.getString("column_name"), rs.getString("data_type"), rs.getString("udt_name"), rs.getString("is_nullable"))
            }
        ).associateBy { it.name }

        assertEquals("member_response", columns.getValue("response").udtName, "response holds the member's answer")
        assertEquals("NO", columns.getValue("response").nullable)
        assertEquals("attendance_mark", columns.getValue("attendance").udtName, "attendance holds the leader's mark")
        assertEquals("NO", columns.getValue("attendance").nullable)
        assertEquals("attendance", columns.getValue("attendance_legacy").udtName, "and the old column survives, untouched")
        assertEquals("YES", columns.getValue("attendance_legacy").nullable)
    }

    @Test
    fun `the legacy column carries no default, so a new row records no legacy value`() {
        // `V7` renamed the column and dropped its NOT NULL; the DEFAULT survived the rename, so a
        // row written afterwards was still stamped 'INVITED' — a value claiming the old schema had
        // said something about a row it never saw. `V8` drops it.
        assertEquals(
            null,
            jdbc.queryForObject(
                "SELECT column_default FROM information_schema.columns " +
                    "WHERE table_schema = 'public' AND table_name = 'person_ensayo' " +
                    "AND column_name = 'attendance_legacy'",
                String::class.java
            ),
            "attendance_legacy must keep only what the rows used to say"
        )
    }

    /**
     * Runs the migration file against the scratch schema.
     *
     * Every `public.` reference is rewritten to the scratch schema, so the same statements that
     * run in production run here, with no copy of the SQL in the test. The file is split by the
     * same rules the server uses: `;` ends a statement except inside `$$` bodies, quoted
     * literals and line comments.
     */
    private fun migrate() {
        statementsOf(script.replace("public.", "\"$SCRATCH\".")).forEach { jdbc.execute(it) }
    }

    private fun storedPairs(): Map<Long, Pair<String, String>> = jdbc.query(
        "SELECT person_id, response::text, attendance::text FROM \"$SCRATCH\".person_ensayo ORDER BY person_id",
        { rs, _ -> rs.getLong("person_id") to (rs.getString("response") to rs.getString("attendance")) }
    ).toMap()

    private fun statementsOf(script: String): List<String> {
        val statements = mutableListOf<String>()
        val current = StringBuilder()
        var index = 0

        while (index < script.length) {
            when {
                script.startsWith("--", index) -> {
                    val end = script.indexOf('\n', index).let { if (it < 0) script.length else it }
                    current.append(script, index, end)
                    index = end
                }
                script.startsWith("$$", index) -> {
                    val end = script.indexOf("$$", index + 2).let { if (it < 0) script.length else it + 2 }
                    current.append(script, index, end)
                    index = end
                }
                script[index] == '\'' || script[index] == '"' -> {
                    val end = quotedEnd(script, index, script[index])
                    current.append(script, index, end)
                    index = end
                }
                script[index] == ';' -> {
                    current.toString().trim().takeIf { it.isNotEmpty() && it.any { c -> !c.isWhitespace() } }
                        ?.let { statements += it }
                    current.clear()
                    index++
                }
                else -> {
                    current.append(script[index])
                    index++
                }
            }
        }

        current.toString().trim().takeIf { it.isNotEmpty() }?.let { statements += it }
        return statements
    }

    private fun quotedEnd(script: String, start: Int, quote: Char): Int {
        var index = start + 1
        while (index < script.length) {
            if (script[index] == quote) {
                if (index + 1 < script.length && script[index + 1] == quote) {
                    index += 2
                    continue
                }
                return index + 1
            }
            index++
        }
        return script.length
    }

    private data class Column(val name: String, val type: String, val udtName: String, val nullable: String)

    private companion object {
        const val SCRATCH = "v7_migration_contract"
        const val REHEARSAL_ID = 990_001L

        /**
         * One row per value the old `attendance` enum could hold, with the pair this migration
         * must give it. `ATTENDED` and `MISSES` have lost their answer: the old column stored
         * only one value, so `INVITED` — "no answer recorded" — is what is true.
         */
        val LEGACY_VALUES: List<Pair<Long, String>> = listOf(
            990_101L to "INVITED",
            990_102L to "CONFIRMED",
            990_103L to "DENIED",
            990_104L to "ATTENDED",
            990_105L to "MISSES"
        )

        val EXPECTED_PAIRS: Map<Long, Pair<String, String>> = mapOf(
            990_101L to ("INVITED" to "PENDING"),
            990_102L to ("CONFIRMED" to "PENDING"),
            990_103L to ("DENIED" to "PENDING"),
            990_104L to ("INVITED" to "ATTENDED"),
            990_105L to ("INVITED" to "MISSES")
        )
    }
}
