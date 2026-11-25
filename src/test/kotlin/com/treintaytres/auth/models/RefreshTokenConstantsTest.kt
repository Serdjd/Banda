package com.treintaytres.auth.models

import jakarta.persistence.Column
import org.hibernate.annotations.ColumnDefault
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** The session window and the `ip_address` width are product decisions: pin them, not just their constant. */
class RefreshTokenConstantsTest {

    @Test
    fun `the declared window and ip bound did not move`() {
        assertEquals(30, RefreshToken.TTL_DAYS)
        assertEquals(Duration.ofDays(30), RefreshToken.TTL)
        assertEquals(Duration.ofDays(30).toMillis(), RefreshToken.TTL.toMillis())
        assertEquals(45, RefreshToken.IP_ADDRESS_MAX_LENGTH)
    }

    @Test
    fun `the column annotations carry the values the constants promise`() {
        val ipAddress = RefreshToken::class.java.getDeclaredField("ipAddress").getAnnotation(Column::class.java)
        assertEquals("ip_address", ipAddress.name)
        assertEquals(45, ipAddress.length, "ip_address width")
        assertEquals(
            Integer.MAX_VALUE,
            RefreshToken::class.java.getDeclaredField("userAgent").getAnnotation(Column::class.java).length
        )

        val expiredAt = RefreshToken::class.java.getDeclaredField("expiredAt")
        assertEquals("expired_at", expiredAt.getAnnotation(Column::class.java).name)
        val columnDefault = expiredAt.getAnnotation(ColumnDefault::class.java).value
        assertEquals("(now() + '30 day'::interval)", columnDefault, "the generated DDL default text")
        assertFalse(columnDefault.contains("+ \""), "no Kotlin concatenation residue: $columnDefault")
    }

    @Test
    fun `a fresh entity starts a full window`() {
        val window = Duration.between(Instant.now(), RefreshToken().expiredAt)
        assertTrue(
            window > Duration.ofDays(30).minusSeconds(5) && window < Duration.ofDays(30).plusSeconds(5),
            "was $window"
        )
    }
}
