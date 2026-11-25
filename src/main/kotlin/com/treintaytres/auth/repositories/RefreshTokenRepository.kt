package com.treintaytres.auth.repositories

import com.treintaytres.auth.models.RefreshToken
import jakarta.transaction.Transactional
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface RefreshTokenRepository: JpaRepository<RefreshToken, Long> {
    @Query("select refresh_token from RefreshToken refresh_token join fetch refresh_token.user where refresh_token.token = :token")
    fun findByTokenWithUser(token: String): RefreshToken?

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(
        "UPDATE RefreshToken refresh_token SET refresh_token.token = :newToken, " +
            "refresh_token.userAgent = :userAgent, refresh_token.ipAddress = :ipAddress, " +
            "refresh_token.expiredAt = :expiredAt " +
            "WHERE refresh_token.id = :id AND refresh_token.token = :currentToken"
    )
    fun rotate(
        id: Long,
        currentToken: String,
        newToken: String,
        userAgent: String,
        ipAddress: String,
        expiredAt: Instant,
    ): Long
}
