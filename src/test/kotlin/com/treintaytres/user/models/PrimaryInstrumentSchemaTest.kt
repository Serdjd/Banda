package com.treintaytres.user.models

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate

/**
 * The column V5 adds, as the running database actually carries it (S10).
 *
 * `ddl-auto: validate` already refuses to start when `Person.primaryPlayedInstrumentType` and
 * the table disagree, but it accepts substitutes for the three properties this migration is
 * about, so they are pinned here: the column is `bigint` (not a `varchar` holding an id), it is
 * nullable (a member may have no primary, and clearing it must stay possible), and it is a
 * foreign key to `played_instrument_type(id)`.
 *
 * The one invariant that has to survive every later write is asserted too: the column cannot
 * state that the instrument is one the member plays, so nothing but the service keeps that
 * true, and a regression there would leave the profile flagging an instrument it does not
 * even list.
 *
 * The backfill's own outcome — "every person who played an instrument when V5 ran now has
 * one" — is deliberately not asserted here. Clearing the primary is a legitimate later write,
 * so a member with instruments and NULL primary becomes a valid row, and a test pinned to the
 * migration moment would start failing on correct data. That outcome belongs to the
 * migration's verification, not to a permanent assertion.
 */
@SpringBootTest
class PrimaryInstrumentSchemaTest {

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Test
    fun `V5 is recorded as applied and successful`() {
        val applied = jdbc.query(
            "SELECT success FROM flyway_schema_history WHERE version = '5'"
        ) { rs, _ -> rs.getBoolean("success") }

        assertEquals(1, applied.size, "V5 must have been applied exactly once to this database")
        assertTrue(applied.single(), "V5 must have applied successfully")
    }

    @Test
    fun `the primary instrument is one nullable bigint column on person`() {
        val columns = jdbc.queryForMap(
            """
            SELECT data_type, is_nullable, column_default
            FROM information_schema.columns
            WHERE table_schema = 'public'
              AND table_name = 'person'
              AND column_name = 'primary_played_instrument_type_id'
            """.trimIndent()
        )

        assertEquals("bigint", columns["data_type"], "the column holds an id, not a copy of the name")
        assertEquals(
            "YES",
            columns["is_nullable"],
            "a member may have no primary instrument, and NULL is the only way to say so"
        )
        assertNull(columns["column_default"], "the column must not invent a primary instrument")
    }

    @Test
    fun `the column is a foreign key to played_instrument_type`() {
        val foreignKeys = jdbc.queryForList(
            """
            SELECT confrelid::regclass::text AS target_table,
                   (SELECT attname FROM pg_attribute
                     WHERE attrelid = c.confrelid AND attnum = c.confkey[1]) AS target_column
            FROM pg_constraint c
            WHERE c.contype = 'f'
              AND c.conrelid = 'public.person'::regclass
              AND EXISTS (
                  SELECT 1 FROM pg_attribute a
                  WHERE a.attrelid = c.conrelid
                    AND a.attnum = ANY (c.conkey)
                    AND a.attname = 'primary_played_instrument_type_id'
              )
            """.trimIndent()
        )

        assertEquals(1, foreignKeys.size, "exactly one foreign key may back the column: $foreignKeys")
        assertEquals("played_instrument_type", foreignKeys.single()["target_table"])
        assertEquals("id", foreignKeys.single()["target_column"])
    }

    @Test
    fun `no member has a primary instrument they do not play`() {
        val notPlayed = count(
            """
            SELECT count(*) FROM public.person p
            WHERE p.primary_played_instrument_type_id IS NOT NULL
              AND NOT EXISTS (
                  SELECT 1 FROM public.person_played_instrument_type ppit
                  WHERE ppit.person_id = p.id
                    AND ppit.played_instrument_type_id = p.primary_played_instrument_type_id
              )
            """.trimIndent()
        )

        assertEquals(
            0,
            notPlayed,
            "the column cannot express that the primary is one of the played instruments, so the service must"
        )
    }

    private fun count(sql: String): Int = jdbc.queryForObject(sql, Int::class.java) ?: -1
}
