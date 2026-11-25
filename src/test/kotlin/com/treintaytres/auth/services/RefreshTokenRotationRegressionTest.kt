package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.requests.LoginUserRequest
import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.exceptions.TokenExpiredException
import com.treintaytres.auth.models.RefreshToken
import com.treintaytres.auth.repositories.RefreshTokenRepository
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.PlayedInstrumentTypeRepository
import com.treintaytres.user.repositories.UserRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.crypto.password.PasswordEncoder
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Round trip over an in-memory stand-in for the `refresh_token` table: the raw value handed to a
 * client is the only value that can be presented again, and a rejected refresh changes nothing.
 */
class RefreshTokenRotationRegressionTest {

    private var nextId = 100L
    private val rows = LinkedHashMap<String, RefreshToken>()
    private val refreshTokenRepository = Mockito.mock(RefreshTokenRepository::class.java)

    init {
        Mockito.`when`(refreshTokenRepository.save(Mockito.any(RefreshToken::class.java))).thenAnswer { invocation ->
            val row = invocation.getArgument<RefreshToken>(0)
            if (row.id == null) row.id = nextId++
            rows[row.token] = row
            row
        }
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(Mockito.anyString())).thenAnswer { invocation ->
            rows[invocation.getArgument<String>(0)]
        }
        Mockito.`when`(
            refreshTokenRepository.rotate(
                Mockito.anyLong(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString()
            )
        ).thenAnswer { invocation ->
            val id = invocation.getArgument<Long>(0)
            val currentToken = invocation.getArgument<String>(1)
            val newToken = invocation.getArgument<String>(2)
            val row = rows[currentToken]
            if (row == null || row.id != id) {
                0L
            } else {
                rows.remove(currentToken)
                row.token = newToken
                rows[newToken] = row
                1L
            }
        }
    }

    private fun hashOf(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.encodeToByteArray())
        .joinToString("") { "%02x".format(it) }

    private fun user(): User = User().apply {
        id = 9L
        email = "round@example.test"
        role = Role.MUSICIAN
    }

    @Test
    fun `refresh round-trip matches the raw token it returned and retires the previous raw token`() {
        val service = RefreshTokenService(refreshTokenRepository)
        val user = user()
        val first = service.createToken(user, "", "")

        val (resolved, second) = service.refresh(first, "client-agent", "1.2.3.4")

        assertSame(user, resolved)
        assertNotEquals(first, second)
        assertTrue(rows.containsKey(hashOf(second)), "persisted hash must equal SHA-256 of the returned raw token")
        assertEquals(1, rows.size, "rotation replaces the row, it does not add one")
        assertThrows(InvalidTokenException::class.java) { service.refresh(first, "", "") }
        val (_, third) = service.refresh(second, "", "")
        assertNotEquals(second, third)
        assertEquals(1, rows.size)
    }

    @Test
    fun `an expired refresh token is rejected and leaves the stored row untouched`() {
        val service = RefreshTokenService(refreshTokenRepository)
        val raw = service.createToken(user(), "", "")
        val hashesBefore = rows.keys.toList()
        rows.values.first().expiredAt = Instant.now().minus(1, ChronoUnit.DAYS)

        assertThrows(TokenExpiredException::class.java) { service.refresh(raw, "client-agent", "9.9.9.9") }

        assertEquals(hashesBefore, rows.keys.toList(), "stored token hash must be unchanged after a rejected refresh")
        assertEquals(hashOf(raw), rows.keys.first())
        assertEquals("", rows.values.first().userAgent, "userAgent must not be overwritten by a rejected refresh")
        assertEquals("", rows.values.first().ipAddress)
    }

    @Test
    fun `login hands the client the raw token whose hash is the stored column`() {
        val userRepository = Mockito.mock(UserRepository::class.java)
        val user = user()
        Mockito.`when`(userRepository.findByEmail("round@example.test")).thenReturn(user)
        val service = AuthenticationService(
            userRepository,
            Mockito.mock(PersonRepository::class.java),
            Mockito.mock(PasswordEncoder::class.java),
            Mockito.mock(AuthenticationManager::class.java),
            RefreshTokenService(refreshTokenRepository),
            Mockito.mock(TokenService::class.java),
            Mockito.mock(PlayedInstrumentTypeRepository::class.java),
        )

        val (loginUser, issued) = service.authenticate(LoginUserRequest("round@example.test", "pw"))

        assertSame(user, loginUser)
        assertTrue(rows.containsKey(hashOf(issued)), "the stored column must be SHA-256 of the value handed to the client")
        assertEquals(240, issued.length)
    }
}
