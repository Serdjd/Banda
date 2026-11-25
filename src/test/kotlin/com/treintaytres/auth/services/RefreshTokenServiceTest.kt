package com.treintaytres.auth.services

import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.exceptions.TokenExpiredException
import com.treintaytres.auth.models.RefreshToken
import com.treintaytres.auth.repositories.RefreshTokenRepository
import com.treintaytres.user.models.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

class RefreshTokenServiceTest {

    @AfterEach
    fun clearContext() {
        SecurityContextHolder.clearContext()
    }

    private fun hashOf(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.encodeToByteArray())
        .joinToString("") { "%02x".format(it) }

    /**
     * A repository whose rotation reports [rotatedRows]. The service passes a fresh expiry, so the
     * tests read the real arguments back instead of matching an unpredictable instant.
     */
    private fun repository(rotatedRows: Long = 1L): RefreshTokenRepository =
        Mockito.mock(RefreshTokenRepository::class.java) { invocation ->
            when (invocation.method.name) {
                "rotate" -> rotatedRows
                "save" -> invocation.getArgument<RefreshToken>(0)
                else -> Mockito.RETURNS_DEFAULTS.answer(invocation)
            }
        }

    private fun rotations(refreshTokenRepository: RefreshTokenRepository) =
        Mockito.mockingDetails(refreshTokenRepository).invocations.filter { it.method.name == "rotate" }

    private fun storedToken(
        id: Long,
        rawToken: String,
        user: User,
        expiredAt: Instant = Instant.now().plus(RefreshToken.TTL),
    ): RefreshToken = RefreshToken().apply {
        this.id = id
        token = hashOf(rawToken)
        this.user = user
        userAgent = "old-agent"
        ipAddress = "0.0.0.1"
        this.expiredAt = expiredAt
    }

    @Test
    fun `createToken stores only the hash and returns the raw token`() {
        val refreshTokenRepository = repository()
        val service = RefreshTokenService(refreshTokenRepository)
        val user = User().apply { id = 5L }

        val issued = service.createToken(user, "client-agent", "10.0.0.7")

        val saved = Mockito.mockingDetails(refreshTokenRepository).invocations
            .single { it.method.name == "save" }
            .getArgument<RefreshToken>(0)
        assertEquals(240, issued.length)
        assertEquals(hashOf(issued), saved.token)
        assertNotEquals(issued, saved.token)
        assertSame(user, saved.user)
        assertEquals("client-agent", saved.userAgent)
        assertEquals("10.0.0.7", saved.ipAddress)
    }

    @Test
    fun `the session window is thirty days`() {
        assertEquals(Duration.ofDays(30), RefreshToken.TTL)
        assertEquals(45, RefreshToken.IP_ADDRESS_MAX_LENGTH)
        val initialWindow = Duration.between(Instant.now(), RefreshToken().expiredAt)
        assertTrue(
            initialWindow > Duration.ofDays(30).minusSeconds(5) && initialWindow < Duration.ofDays(30).plusSeconds(5),
            "a new refresh token must start with a 30-day window, was $initialWindow"
        )
    }

    @Test
    fun `refresh hashes the presented token once and persists the rotated hash`() {
        val refreshTokenRepository = repository()
        val service = RefreshTokenService(refreshTokenRepository)
        val user = User().apply { id = 7L }
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(hashOf("current-raw-token")))
            .thenReturn(storedToken(11L, "current-raw-token", user))

        val (rotatedUser, newToken) = service.refresh("current-raw-token", "new-agent", "10.1.1.1")

        assertSame(user, rotatedUser)
        assertNotEquals("current-raw-token", newToken)
        val rotation = rotations(refreshTokenRepository).single()
        assertEquals(11L, rotation.getArgument<Long>(0))
        assertEquals(hashOf("current-raw-token"), rotation.getArgument<String>(1))
        assertEquals(hashOf(newToken), rotation.getArgument<String>(2))
        assertEquals("new-agent", rotation.getArgument<String>(3))
        assertEquals("10.1.1.1", rotation.getArgument<String>(4))
    }

    @Test
    fun `refresh keeps the stored metadata when the client omits it`() {
        val refreshTokenRepository = repository()
        val service = RefreshTokenService(refreshTokenRepository)
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(hashOf("quiet-raw")))
            .thenReturn(storedToken(19L, "quiet-raw", User().apply { id = 2L }))

        service.refresh("quiet-raw", "", "  ")

        val rotation = rotations(refreshTokenRepository).single()
        assertEquals("old-agent", rotation.getArgument<String>(3))
        assertEquals("0.0.0.1", rotation.getArgument<String>(4))
    }

    @Test
    fun `refresh extends the session window from the moment of rotation`() {
        val refreshTokenRepository = repository()
        val service = RefreshTokenService(refreshTokenRepository)
        val stored = storedToken(17L, "sliding-raw", User().apply { id = 6L })
        stored.expiredAt = Instant.now().plus(1, ChronoUnit.DAYS)
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(hashOf("sliding-raw"))).thenReturn(stored)
        val before = Instant.now()

        service.refresh("sliding-raw", "", "")

        val renewedExpiry = rotations(refreshTokenRepository).single().getArgument<Instant>(5)
        assertTrue(renewedExpiry.isAfter(stored.expiredAt), "rotation must push the expiry forward")
        assertTrue(
            renewedExpiry.isAfter(before.plus(RefreshToken.TTL).minusSeconds(5)) &&
                renewedExpiry.isBefore(Instant.now().plus(RefreshToken.TTL).plusSeconds(5)),
            "expiry must be now + TTL, was $renewedExpiry"
        )
    }

    @Test
    fun `refresh works without any authenticated principal`() {
        SecurityContextHolder.getContext().authentication = AnonymousAuthenticationToken(
            "anonymous-key",
            "anonymousUser",
            listOf(SimpleGrantedAuthority("ROLE_ANONYMOUS"))
        )
        val refreshTokenRepository = repository()
        val service = RefreshTokenService(refreshTokenRepository)
        val user = User().apply { id = 9L }
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(hashOf("anonymous-raw")))
            .thenReturn(storedToken(21L, "anonymous-raw", user))

        val (rotatedUser, newToken) = service.refresh("anonymous-raw", "", "")

        assertSame(user, rotatedUser)
        assertNotEquals("anonymous-raw", newToken)
    }

    @Test
    fun `refresh rejects an unknown token`() {
        val refreshTokenRepository = repository()
        val service = RefreshTokenService(refreshTokenRepository)
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(hashOf("unknown-raw"))).thenReturn(null)

        assertThrows(InvalidTokenException::class.java) { service.refresh("unknown-raw", "", "") }
        assertTrue(rotations(refreshTokenRepository).isEmpty(), "an unknown token must not reach the UPDATE")
    }

    @Test
    fun `refresh rejects an expired refresh token`() {
        val refreshTokenRepository = repository()
        val service = RefreshTokenService(refreshTokenRepository)
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(hashOf("stale-raw")))
            .thenReturn(
                storedToken(
                    13L,
                    "stale-raw",
                    User().apply { id = 8L },
                    expiredAt = Instant.now().minus(1, ChronoUnit.DAYS)
                )
            )

        assertThrows(TokenExpiredException::class.java) { service.refresh("stale-raw", "", "") }
        assertTrue(rotations(refreshTokenRepository).isEmpty(), "an expired token must not reach the UPDATE")
    }

    @Test
    fun `refresh rejects the token when the rotation updates no row`() {
        val refreshTokenRepository = repository(rotatedRows = 0L)
        val service = RefreshTokenService(refreshTokenRepository)
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(hashOf("raced-raw")))
            .thenReturn(storedToken(15L, "raced-raw", User().apply { id = 4L }))

        assertThrows(InvalidTokenException::class.java) { service.refresh("raced-raw", "", "") }
    }
}
