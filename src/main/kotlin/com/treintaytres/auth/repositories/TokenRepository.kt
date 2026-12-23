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
    @Query("UPDATE Token token SET token.user.id = :userId, token.usedAt = current_timestamp WHERE token.id = :tokenId AND token.user IS NULL AND token.usedAt IS NULL AND token.revokedAt IS NULL")
    fun consumeToken(tokenId: Long, userId: Long): Int
    fun findTokenByToken(token: UUID, limit: Limit): MutableList<Token>

    /**
     * Serialises invitation issuing for one address (S7).
     *
     * `pg_advisory_xact_lock` blocks until the lock is free and is released by the transaction that
     * took it, so the caller's decision — create, answer the pending invitation, or refuse — is
     * taken by one transaction at a time. The value is the key: `lower(email)` as PostgreSQL hashes
     * it, so `qa.person@banda.test` and `QA.Person@banda.test` are the same person here.
     *
     * The wrapper is what makes this callable from Spring Data: the function itself returns `void`
     * and PostgreSQL hands that back as an unmappable column, so the lock is taken inside a
     * subquery and the row count is read instead — the lock is acquired all the same, because
     * counting the subquery has to evaluate it.
     */
    @Query(
        value = "SELECT count(*) FROM (SELECT pg_advisory_xact_lock(hashtext(lower(:email)))) AS acquired",
        nativeQuery = true
    )
    fun lockInvitationFor(email: String): Long

    /**
     * The invitations nobody has used yet for an address, oldest first.
     *
     * `lower(...)` on both sides because the rule is one invitation per *person*, and the address
     * is typed by hand in both places; `used_at IS NULL` because a consumed invitation is history
     * and its address may be invited again. `Limit` keeps the caller from loading the duplicates
     * this table already holds for one address.
     */
    @Query(
        """
        SELECT token FROM Token token
        WHERE lower(token.inviteeEmail) = lower(:email) AND token.usedAt IS NULL AND token.revokedAt IS NULL
        ORDER BY token.id
        """
    )
    fun findLiveInvitationsByEmail(email: String, limit: Limit): MutableList<Token>

    /** Every sent invitation, newest first; equal instants break the tie by newest id. */
    @Query(
        """
        SELECT token FROM Token token
        ORDER BY token.createdAt DESC, token.id DESC
        """
    )
    fun findAllNewestFirst(): MutableList<Token>
}
