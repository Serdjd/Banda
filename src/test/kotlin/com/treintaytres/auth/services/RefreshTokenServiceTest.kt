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
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit

class RefreshTokenServiceTest {

    private val refreshTokenRepository = Mockito.mock(RefreshTokenRepository::class.java)
    private val service = RefreshTokenService(refreshTokenRepository)

    @AfterEach
    fun clearContext() {
        SecurityContextHolder.clearContext()
    }

    private fun hashOf(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.encodeToByteArray())
        .joinToString("") { "%02x".format(it) }

    @Test
    fun `createToken stores only the hash and returns the raw token`() {
        val user = User().apply { id = 5L }
        Mockito.`when`(refreshTokenRepository.save(Mockito.any(RefreshToken::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<RefreshToken>(0) }

        val issued = service.createToken(user, "client-agent", "10.0.0.7")

        val captor = ArgumentCaptor.forClass(RefreshToken::class.java)
        Mockito.verify(refreshTokenRepository).save(captor.capture())
        val stored = captor.value
        assertEquals(240, issued.length)
        assertEquals(hashOf(issued), stored.token)
        assertNotEquals(issued, stored.token)
        assertSame(user, stored.user)
        assertEquals("client-agent", stored.userAgent)
        assertEquals("10.0.0.7", stored.ipAddress)
    }

    @Test
    fun `refresh hashes the presented token once and persists the rotated hash`() {
        val user = User().apply { id = 7L }
        val stored = RefreshToken().apply {
            id = 11L
            token = hashOf("current-raw-token")
            this.user = user
            userAgent = "old-agent"
            ipAddress = "0.0.0.1"
        }
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(hashOf("current-raw-token")))
            .thenReturn(stored)
        Mockito.`when`(
            refreshTokenRepository.rotate(
                Mockito.anyLong(),
                Mockito.anyString(),
                Mockito.anyString(),
                Mockito.anyString(),
                Mockito.anyString()
            )
        ).thenReturn(1L)

        val (rotatedUser, newToken) = service.refresh("current-raw-token", "new-agent", "10.1.1.1")

        assertSame(user, rotatedUser)
        assertNotEquals("current-raw-token", newToken)
        Mockito.verify(refreshTokenRepository)
            .rotate(11L, hashOf("current-raw-token"), hashOf(newToken), "new-agent", "10.1.1.1")
    }

    @Test
    fun `refresh works without any authenticated principal`() {
        SecurityContextHolder.getContext().authentication = AnonymousAuthenticationToken(
            "anonymous-key",
            "anonymousUser",
            listOf(SimpleGrantedAuthority("ROLE_ANONYMOUS"))
        )
        val user = User().apply { id = 9L }
        val stored = RefreshToken().apply {
            id = 21L
            token = hashOf("anonymous-raw")
            this.user = user
            userAgent = ""
            ipAddress = ""
        }
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(hashOf("anonymous-raw")))
            .thenReturn(stored)
        Mockito.`when`(refreshTokenRepository.rotate(Mockito.anyLong(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString()))
            .thenReturn(1L)

        val (rotatedUser, newToken) = service.refresh("anonymous-raw", "", "")

        assertSame(user, rotatedUser)
        assertNotEquals("anonymous-raw", newToken)
    }

    @Test
    fun `refresh rejects an unknown token`() {
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(Mockito.anyString())).thenReturn(null)

        assertThrows(InvalidTokenException::class.java) { service.refresh("unknown-raw", "", "") }
        Mockito.verify(refreshTokenRepository, Mockito.never())
            .rotate(Mockito.anyLong(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString())
    }

    @Test
    fun `refresh rejects an expired refresh token`() {
        val stored = RefreshToken().apply {
            id = 13L
            token = hashOf("stale-raw")
            user = User().apply { id = 8L }
            userAgent = ""
            ipAddress = ""
            expiredAt = Instant.now().minus(1, ChronoUnit.DAYS)
        }
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(hashOf("stale-raw")))
            .thenReturn(stored)

        assertThrows(TokenExpiredException::class.java) { service.refresh("stale-raw", "", "") }
        Mockito.verify(refreshTokenRepository, Mockito.never())
            .rotate(Mockito.anyLong(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString())
    }

    @Test
    fun `refresh rejects the token when the rotation updates no row`() {
        val stored = RefreshToken().apply {
            id = 15L
            token = hashOf("raced-raw")
            user = User().apply { id = 4L }
            userAgent = ""
            ipAddress = ""
        }
        Mockito.`when`(refreshTokenRepository.findByTokenWithUser(hashOf("raced-raw")))
            .thenReturn(stored)
        Mockito.`when`(refreshTokenRepository.rotate(Mockito.anyLong(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString(), Mockito.anyString()))
            .thenReturn(0L)

        assertThrows(InvalidTokenException::class.java) { service.refresh("raced-raw", "", "") }
    }
}
