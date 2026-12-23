package com.treintaytres.auth.services

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate

/**
 * Contract of `V9__token_revocation.sql` (S2).
 *
 * The column is the nullable instant a revocation happened, matching `used_at` and `expired_at`:
 * a row that was never revoked carries no value and no default may invent one.
 */
@SpringBootTest
class TokenRevocationMigrationTest {

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private val script: String
        get() = java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/resources/db/migration/V9__token_revocation.sql")
        )

    @Test
    fun `the migration adds a nullable revocation instant guarded like its siblings`() {
        val normalized = script.replace(Regex("\\s+"), " ")

        assertTrue(
            normalized.contains(
                "ALTER TABLE public.token ADD COLUMN IF NOT EXISTS revoked_at timestamp with time zone"
            ),
            "V9 adds revoked_at with the same timestamp type as used_at/expired_at, idempotently: $normalized"
        )
    }

    @Test
    fun `V9 is recorded as applied and successful`() {
        val applied = jdbc.query(
            "SELECT success FROM flyway_schema_history WHERE version = '9'"
        ) { rs, _ -> rs.getBoolean("success") }

        assertEquals(1, applied.size, "V9 must have been applied exactly once to this database")
        assertTrue(applied.single(), "V9 must have applied successfully")
    }

    @Test
    fun `the token table carries a nullable timestamp with time zone and no default`() {
        val column = jdbc.queryForMap(
            """
            SELECT data_type, is_nullable, column_default
            FROM information_schema.columns
            WHERE table_schema = 'public'
              AND table_name = 'token'
              AND column_name = 'revoked_at'
            """.trimIndent()
        )

        assertEquals("timestamp with time zone", column["data_type"])
        assertEquals("YES", column["is_nullable"])
        assertNull(column["column_default"], "a fresh invitation is not revoked")
    }
}
