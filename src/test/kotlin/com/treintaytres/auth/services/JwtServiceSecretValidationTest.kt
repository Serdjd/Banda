package com.treintaytres.auth.services

import org.junit.jupiter.api.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

/**
 * S1: the signing key is validated when the service is built, so a blank or too short
 * secret stops startup with a named cause instead of surfacing later as a 500 on the
 * first request that needs a token: the minimum is the size of the algorithm the service
 * signs with, `Jwts.SIG.HS512`, so 64 decoded bytes (512 bits).
 */
class JwtServiceSecretValidationTest {

    private val expiration = 3_600_000L

    @Test
    fun `an empty secret key is rejected at construction`() {
        assertFailsWith<IllegalArgumentException> { JwtServiceImpl("", expiration) }
    }

    @Test
    fun `a secret key shorter than 128 bits is rejected at construction`() {
        // Base64 of the 16 bytes "0123456789abcdef", which is 128 bits.
        assertFailsWith<IllegalArgumentException> { JwtServiceImpl("MDEyMzQ1Njc4OWFiY2RlZg==", expiration) }
    }

    @Test
    fun `a 256 bit secret key is rejected because signing uses HS512`() {
        // Base64 of 32 bytes: enough for HS256, rejected because the service signs with HS512.
        val failure = assertFailsWith<IllegalArgumentException> {
            JwtServiceImpl("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=", expiration)
        }

        val message = failure.message.orEmpty()
        assertContains(message, "spring.security.jwt.secret-key")
        assertContains(message, "HS512")
        assertContains(message, "64 bytes")
        assertContains(message, "openssl rand -base64 64")
    }

    @Test
    fun `a 384 bit secret key is rejected as well`() {
        // Base64 of 48 bytes: what the old `openssl rand -base64 48` hint produced, which let the
        // service start and then failed every login with a jjwt WeakKeyException.
        val failure = assertFailsWith<IllegalArgumentException> {
            JwtServiceImpl(
                "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWYwMTIzNDU2Nzg5YWJjZGVm",
                expiration
            )
        }

        assertContains(failure.message.orEmpty(), "decodes to 48 bytes")
    }

    @Test
    fun `a 512 bit secret key is accepted`() {
        // Base64 of the 64 bytes "0123456789abcdef" repeated four times.
        JwtServiceImpl(
            "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWYwMTIzNDU2Nzg5YWJjZGVmMDEyMzQ1Njc4OWFiY2RlZg==",
            expiration
        )
    }
}
