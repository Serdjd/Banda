package com.treintaytres.auth.services

import org.junit.jupiter.api.Test
import kotlin.test.assertFailsWith

/**
 * S2: the signing key is validated when the service is built, so a blank or too short
 * secret stops startup with a named cause instead of surfacing later as a 500 on the
 * first request that needs a token.
 */
class JwtServiceSecretValidationTest {

    private val expiration = 3_600_000L

    @Test
    fun `an empty secret key is rejected at construction`() {
        assertFailsWith<IllegalArgumentException> { JwtServiceImpl("", expiration) }
    }

    @Test
    fun `a secret key shorter than 256 bits is rejected at construction`() {
        // Base64 of the 16 bytes "0123456789abcdef", which is 128 bits.
        assertFailsWith<IllegalArgumentException> { JwtServiceImpl("MDEyMzQ1Njc4OWFiY2RlZg==", expiration) }
    }

    @Test
    fun `a 256 bit secret key is accepted`() {
        // Base64 of the 32 bytes "0123456789abcdef0123456789abcdef".
        JwtServiceImpl("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", expiration)
    }
}
