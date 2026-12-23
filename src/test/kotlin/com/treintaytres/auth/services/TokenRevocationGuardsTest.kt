package com.treintaytres.auth.services

import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.repositories.TokenRepository
import com.treintaytres.user.repositories.GroupRepository
import com.treintaytres.user.repositories.UserRepository
import java.time.Instant
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional

/**
 * S2 guards: a revoked invitation is excluded from the pending lookup and from every claim,
 * validateToken refuses it as an invalid token, and the two new service operations run in a
 * transaction.
 */
class TokenRevocationGuardsTest {

    @Test
    fun `token consumption guard requires the token to be unrevoked`() {
        val consumeMethod = TokenRepository::class.java.getDeclaredMethod(
            "consumeToken",
            Long::class.javaPrimitiveType,
            Long::class.javaPrimitiveType
        )
        val query = consumeMethod.getAnnotation(Query::class.java).value.lowercase()

        assertTrue(query.contains("token.user is null"), query)
        assertTrue(query.contains("token.usedat is null"), query)
        assertTrue(query.contains("token.revokedat is null"), "revoked tokens must not be consumed: $query")
    }

    @Test
    fun `the live invitation lookup excludes revoked invitations`() {
        val finder = TokenRepository::class.java.getDeclaredMethod(
            "findLiveInvitationsByEmail",
            String::class.java,
            org.springframework.data.domain.Limit::class.java
        )
        val query = finder.getAnnotation(Query::class.java).value.lowercase()

        assertTrue(query.contains("lower(token.inviteeemail) = lower(:email)"), query)
        assertTrue(query.contains("token.usedat is null"), query)
        assertTrue(query.contains("token.revokedat is null"), "a revoked row is not pending: $query")
    }

    @Test
    fun `the invitation listing reads newest first with an id tie break`() {
        val listing = TokenRepository::class.java.getDeclaredMethod("findAllNewestFirst")
        val query = listing.getAnnotation(Query::class.java).value
            .lowercase()
            .replace(Regex("\\s+"), " ")

        assertTrue(query.contains("from token token"), "the listing reads invitations: $query")
        assertTrue(
            query.contains("order by token.createdat desc, token.id desc"),
            "the listing is newest first and deterministic on equal instants: $query"
        )
    }

    @Test
    fun `validateToken refuses a revoked invitation as an invalid token`() {
        val tokenId = UUID.randomUUID()
        val revokedToken = Token().apply {
            token = tokenId
            expiredAt = Instant.now().plusSeconds(60)
            inviteeEmail = "invitee@example.test"
            revokedAt = Instant.now()
        }
        val repository = Mockito.mock(TokenRepository::class.java)
        Mockito.`when`(
            repository.findTokenByToken(tokenId, org.springframework.data.domain.Limit.of(1))
        ).thenReturn(mutableListOf(revokedToken))
        val service = TokenService(
            repository,
            Mockito.mock(GroupRepository::class.java),
            Mockito.mock(UserRepository::class.java)
        )

        assertThrows(InvalidTokenException::class.java) {
            service.validateToken(tokenId)
        }
    }

    @Test
    fun `listing and revoking invitations are transactional service operations`() {
        val listMethod = TokenService::class.java.getDeclaredMethod("listInvitations")
        val revokeMethod = TokenService::class.java.getDeclaredMethod(
            "revokeInvitation",
            Long::class.javaPrimitiveType
        )

        assertNotNull(
            listMethod.getAnnotation(Transactional::class.java),
            "the list reads lazy group and creator fields while its transaction is open"
        )
        assertNotNull(
            revokeMethod.getAnnotation(Transactional::class.java),
            "the revocation decides and mutates one invitation in a single transaction"
        )
    }
}
