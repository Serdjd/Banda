package com.treintaytres.user.models

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate

/**
 * The column V4 adds, as the running database actually carries it (S9).
 *
 * `ddl-auto: validate` already refuses to start when `Person.photoUrl` and the table
 * disagree; this pins the two properties Hibernate would accept a substitute for — a
 * `varchar` wide enough to hold a path would validate, and so would a NOT NULL column with
 * a default — and the meaning of the default: a member without a photo has no path.
 */
@SpringBootTest
class PersonPhotoSchemaTest {

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Test
    fun `photo_url is a nullable text column`() {
        val columns = jdbc.queryForMap(
            """
            SELECT data_type, is_nullable, column_default
            FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = 'person' AND column_name = 'photo_url'
            """.trimIndent()
        )

        assertEquals("text", columns["data_type"])
        assertEquals("YES", columns["is_nullable"], "a member without a photo has no path, and NULL is how it says so")
        assertNull(columns["column_default"], "the column must not invent a photo")
    }

    @Test
    fun `a freshly created person has no photo`() {
        assertNull(Person().photoUrl)
    }
}
