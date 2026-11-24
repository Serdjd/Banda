package com.treintaytres.auth.repositories

import com.treintaytres.auth.models.Token
import jakarta.transaction.Transactional
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.util.UUID

interface TokenRepository : JpaRepository<Token, Long> {
    @Modifying
    @Transactional
    @Query("UPDATE Token token SET token.user.id = :userId, token.usedAt = current_timestamp WHERE token.id = :tokenId AND token.user IS NULL AND token.usedAt IS NULL")
    fun consumeToken(tokenId: Long, userId: Long): Int
    fun findTokenByToken(token: UUID, limit: Limit): MutableList<Token>
}
