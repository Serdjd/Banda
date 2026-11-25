package com.treintaytres.auth.services

import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.exceptions.TokenExpiredException
import com.treintaytres.auth.models.RefreshToken
import com.treintaytres.auth.repositories.RefreshTokenRepository
import com.treintaytres.user.models.User
import org.springframework.stereotype.Service
import java.time.Instant
import java.security.MessageDigest
import java.security.SecureRandom

@Service
class RefreshTokenService(
    private val refreshTokenRepository: RefreshTokenRepository,
) {
    private fun hashToken(refreshToken: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(refreshToken.encodeToByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun buildToken(): String {
        val bytes = ByteArray(120)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /**
     * Persists the hash of a fresh token and returns the raw value: only the client holds it,
     * and the database never stores a usable token.
     */
    fun createToken(
        user: User,
        userAgent: String,
        ipAddress: String,
    ): String {
        val refreshToken = buildToken()
        refreshTokenRepository.save(
            RefreshToken().apply {
                this.user = user
                this.token = hashToken(refreshToken)
                this.userAgent = userAgent
                this.ipAddress = ipAddress
            }
        )
        return refreshToken
    }

    /**
     * Resolves the user from the refresh token itself, so the caller never depends on an
     * authenticated principal, and rotates it. The returned raw token is the one whose hash
     * was just persisted.
     */
    fun refresh(
        currentToken: String,
        userAgent: String,
        ipAddress: String,
    ): Pair<User, String> {
        val storedToken = refreshTokenRepository.findByTokenWithUser(hashToken(currentToken))
            ?: throw InvalidTokenException()
        if (storedToken.isExpired()) throw TokenExpiredException()
        val user = storedToken.user ?: throw InvalidTokenException()
        val tokenId = storedToken.id ?: throw InvalidTokenException()

        val newToken = buildToken()
        val rotatedRows = refreshTokenRepository.rotate(
            id = tokenId,
            currentToken = storedToken.token,
            newToken = hashToken(newToken),
            userAgent = userAgent.ifBlank { storedToken.userAgent },
            ipAddress = ipAddress.ifBlank { storedToken.ipAddress },
            expiredAt = Instant.now().plus(RefreshToken.TTL),
        )
        if (rotatedRows != 1L) throw InvalidTokenException()

        return Pair(user, newToken)
    }
}
