package com.treintaytres.auth.repositories

import com.treintaytres.auth.models.RefreshToken
import com.treintaytres.user.models.User
import jakarta.transaction.Transactional
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface RefreshTokenRepository: JpaRepository<RefreshToken, Long> {
    @Transactional
    @Modifying
    @Query("UPDATE RefreshToken refresh_token SET refresh_token.token = :newToken WHERE refresh_token.user = :user AND refresh_token.token = :currentToken")
    fun updateRefreshToken(currentToken: String, newToken: String, user: User): Long
}