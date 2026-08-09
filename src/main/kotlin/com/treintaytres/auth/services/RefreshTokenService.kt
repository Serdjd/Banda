package com.treintaytres.auth.services

import com.treintaytres.auth.models.RefreshToken
import com.treintaytres.auth.repositories.RefreshTokenRepository
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.user.models.User
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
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

    fun createToken(
        user: User,
        userAgent: String,
        ipAddress: String,
    ): String {
        val refreshToken = buildToken()
        val token = refreshTokenRepository.save(
            RefreshToken().apply {
                this.user = user
                this.token = hashToken(refreshToken)
                this.userAgent = userAgent
                this.ipAddress = ipAddress
            }
        )
        return token.token
    }

    fun refresh(
        currentToken: String
    ): String {
        val newToken = buildToken()
        val token = refreshTokenRepository.updateRefreshToken(
            hashToken(currentToken),
            hashToken(newToken),
            currentUser()
        )
        return newToken
    }
}