package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.requests.LoginUserRequest
import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.exceptions.TokenExpiredException
import com.treintaytres.auth.models.RefreshToken
import com.treintaytres.auth.repositories.RefreshTokenRepository
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.GroupRepository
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
 * client is the only value that can be presented again, a rejected refresh changes nothing, and a
 * successful rotation renews the whole window.
 */
class RefreshTokenRotationRegressionTest {

    private var nextId = 100L
    private val rows = LinkedHashMap<String, RefreshToken>()

    private val refreshTokenRepository: RefreshTokenRepository =
        Mockito.mock(RefreshTokenRepository::class.java) { invocation ->
            when (invocation.method.name) {
                "save" -> invocation.getArgument<RefreshToken>(0).also { row ->
                    if (row.id == null) row.id = nextId++
                    rows[row.token] = row
                }
                "findByTokenWithUser" -> rows[invocation.getArgument<String>(0)]
                "rotate" -> {
                    val rowId = invocation.getArgument<Long>(0)
                    val currentToken = invocation.getArgument<String>(1)
                    val newToken = invocation.getArgument<String>(2)
                    val row = rows[currentToken]
                    if (row == null || row.id != rowId) {
                        0L
                    } else {
                        rows.remove(currentToken)
                        row.token = newToken
                        row.userAgent = invocation.getArgument<String>(3)
                        row.ipAddress = invocation.getArgument<String>(4)
                        row.expiredAt = invocation.getArgument<Instant>(5)
                        rows[newToken] = row
                        1L
                    }
                }
                else -> Mockito.RETURNS_DEFAULTS.answer(invocation)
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

    private fun onlyRow(): RefreshToken = rows.values.single()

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
        assertEquals("client-agent", onlyRow().userAgent)
        assertEquals("1.2.3.4", onlyRow().ipAddress)
        assertThrows(InvalidTokenException::class.java) { service.refresh(first, "", "") }
        val (_, third) = service.refresh(second, "", "")
        assertNotEquals(second, third)
        assertEquals(1, rows.size)
        assertEquals("client-agent", onlyRow().userAgent, "omitted metadata must not erase what is stored")
        assertEquals("1.2.3.4", onlyRow().ipAddress)
    }

    @Test
    fun `a successful rotation pushes the expiry a full window forward`() {
        val service = RefreshTokenService(refreshTokenRepository)
        val raw = service.createToken(user(), "", "")
        onlyRow().expiredAt = Instant.now().plus(1, ChronoUnit.DAYS)

        service.refresh(raw, "", "")

        assertTrue(
            onlyRow().expiredAt.isAfter(Instant.now().plus(29, ChronoUnit.DAYS)),
            "a rotated token must live a full window again, was ${onlyRow().expiredAt}"
        )
    }

    @Test
    fun `an expired refresh token is rejected and leaves the stored row untouched`() {
        val service = RefreshTokenService(refreshTokenRepository)
        val raw = service.createToken(user(), "", "")
        val hashesBefore = rows.keys.toList()
        onlyRow().expiredAt = Instant.now().minus(1, ChronoUnit.DAYS)

        assertThrows(TokenExpiredException::class.java) { service.refresh(raw, "client-agent", "9.9.9.9") }

        assertEquals(hashesBefore, rows.keys.toList(), "stored token hash must be unchanged after a rejected refresh")
        assertEquals(hashOf(raw), rows.keys.first())
        assertEquals("", onlyRow().userAgent, "userAgent must not be overwritten by a rejected refresh")
        assertEquals("", onlyRow().ipAddress)
        assertTrue(onlyRow().expiredAt.isBefore(Instant.now()), "expiry must stay untouched")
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
            Mockito.mock(GroupRepository::class.java),
        )

        val (loginUser, issued) = service.authenticate(LoginUserRequest("round@example.test", "pw"))

        assertSame(user, loginUser)
        assertTrue(rows.containsKey(hashOf(issued)), "the stored column must be SHA-256 of the value handed to the client")
        assertEquals(240, issued.length)
    }
}
