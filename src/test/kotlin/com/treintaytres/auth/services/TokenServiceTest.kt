package com.treintaytres.auth.services

import com.treintaytres.auth.models.Token
import com.treintaytres.auth.repositories.TokenRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.GroupRepository
import com.treintaytres.user.repositories.UserRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import jakarta.persistence.EntityNotFoundException
import jakarta.persistence.JoinColumn
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.util.Optional

class TokenServiceTest {
    @Test
    fun `unused invitation user relation is nullable in the persistence mapping`() {
        val joinColumn = Token::class.java.getDeclaredField("user")
            .getAnnotation(JoinColumn::class.java)

        org.junit.jupiter.api.Assertions.assertTrue(joinColumn.nullable)
    }

    @Test
    fun `token consumption claims only an unconsumed token and reports affected rows`() {
        val consumeMethod = TokenRepository::class.java.getDeclaredMethod(
            "consumeToken",
            Long::class.javaPrimitiveType,
            Long::class.javaPrimitiveType
        )
        val query = consumeMethod.getAnnotation(Query::class.java).value.lowercase()

        assertEquals(Int::class.javaPrimitiveType, consumeMethod.returnType)
        org.junit.jupiter.api.Assertions.assertTrue(query.contains("token.user is null"))
        org.junit.jupiter.api.Assertions.assertTrue(query.contains("token.usedat is null"))
    }

    @Test
    fun `failed conditional token claim rejects duplicate consumption`() {
        val tokenRepository = Mockito.mock(TokenRepository::class.java)
        Mockito.`when`(tokenRepository.consumeToken(13L, 21L)).thenReturn(0)
        val service = TokenService(
            tokenRepository,
            Mockito.mock(GroupRepository::class.java),
            Mockito.mock(UserRepository::class.java)
        )

        org.junit.jupiter.api.Assertions.assertThrows(
            com.treintaytres.auth.exceptions.TokenAlreadyUsedException::class.java
        ) {
            service.consumeToken(13L, 21L)
        }
    }

    @Test
    fun `generated invitation token retains inviter selected group`() {
        val group = Group().apply {
            id = 12L
            name = "Clarinet section"
        }
        val inviter = User().apply { email = "leader@example.test" }
        val groupRepository = Mockito.mock(GroupRepository::class.java)
        val tokenRepository = Mockito.mock(TokenRepository::class.java)
        Mockito.`when`(groupRepository.findById(group.id)).thenReturn(Optional.of(group))
        Mockito.doAnswer { invocation ->
            val saved = invocation.getArgument<Token>(0)
            saved.createdAt = Instant.now()
            saved.expiredAt = saved.createdAt.plusSeconds(86_400)
            saved
        }.`when`(tokenRepository).save(Mockito.any(Token::class.java))

        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(inviter, null)
        try {
            val response = TokenService(
                tokenRepository,
                groupRepository,
                Mockito.mock(UserRepository::class.java)
            )
                .generateToken(group.id, "  invitee@example.test  ")
            val tokenCaptor = ArgumentCaptor.forClass(Token::class.java)
            Mockito.verify(tokenRepository).save(tokenCaptor.capture())

            assertEquals(response.token, tokenCaptor.value.token)
            assertSame(group, tokenCaptor.value.group)
            assertSame(inviter, tokenCaptor.value.createdBy)
            assertEquals("invitee@example.test", tokenCaptor.value.inviteeEmail)
        } finally {
            SecurityContextHolder.clearContext()
        }
    }

    @Test
    fun `generated invitation token without a group stores no group`() {
        val inviter = User().apply { email = "leader@example.test" }
        val groupRepository = Mockito.mock(GroupRepository::class.java)
        val tokenRepository = Mockito.mock(TokenRepository::class.java)
        Mockito.doAnswer { invocation ->
            val saved = invocation.getArgument<Token>(0)
            saved.createdAt = Instant.now()
            saved.expiredAt = saved.createdAt.plusSeconds(86_400)
            saved
        }.`when`(tokenRepository).save(Mockito.any(Token::class.java))

        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(inviter, null)
        try {
            val response = TokenService(
                tokenRepository,
                groupRepository,
                Mockito.mock(UserRepository::class.java)
            )
                .generateToken(null, "  invitee@example.test  ")
            val tokenCaptor = ArgumentCaptor.forClass(Token::class.java)
            Mockito.verify(tokenRepository).save(tokenCaptor.capture())

            assertEquals(response.token, tokenCaptor.value.token)
            org.junit.jupiter.api.Assertions.assertNull(tokenCaptor.value.group)
            assertEquals(null, response.groupId)
            assertSame(inviter, tokenCaptor.value.createdBy)
            assertEquals("invitee@example.test", tokenCaptor.value.inviteeEmail)
            Mockito.verifyNoInteractions(groupRepository)
        } finally {
            SecurityContextHolder.clearContext()
        }
    }

    @Test
    fun `unknown group rejects invitation before saving token`() {
        val inviter = User().apply { email = "leader@example.test" }
        val groupRepository = Mockito.mock(GroupRepository::class.java)
        val tokenRepository = Mockito.mock(TokenRepository::class.java)
        Mockito.`when`(groupRepository.findById(404L)).thenReturn(Optional.empty())
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(inviter, null)

        try {
            val error = org.junit.jupiter.api.Assertions.assertThrows(EntityNotFoundException::class.java) {
                TokenService(tokenRepository, groupRepository, Mockito.mock(UserRepository::class.java))
                    .generateToken(404L, "invitee@example.test")
            }

            assertEquals("Group with id 404 not found", error.message)
            Mockito.verify(tokenRepository, Mockito.never()).save(Mockito.any(Token::class.java))
        } finally {
            SecurityContextHolder.clearContext()
        }
    }

    @Test
    fun `inactive group rejects a new invitation before saving token`() {
        val inviter = User().apply { email = "leader@example.test" }
        val group = Group().apply {
            id = 15L
            name = "Inactive section"
            active = false
        }
        val groupRepository = Mockito.mock(GroupRepository::class.java)
        val tokenRepository = Mockito.mock(TokenRepository::class.java)
        Mockito.`when`(groupRepository.findById(group.id)).thenReturn(Optional.of(group))
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(inviter, null)

        try {
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException::class.java) {
                TokenService(tokenRepository, groupRepository, Mockito.mock(UserRepository::class.java))
                    .generateToken(group.id, "invitee@example.test")
            }
            Mockito.verify(tokenRepository, Mockito.never()).save(Mockito.any(Token::class.java))
        } finally {
            SecurityContextHolder.clearContext()
        }
    }

    @Test
    fun `invitation token without a group is valid when it names its recipient`() {
        val tokenId = java.util.UUID.randomUUID()
        val emailOnlyToken = Token().apply {
            token = tokenId
            expiredAt = java.time.Instant.now().plusSeconds(60)
            inviteeEmail = "invitee@example.test"
        }
        val tokenRepository = Mockito.mock(TokenRepository::class.java)
        Mockito.`when`(
            tokenRepository.findTokenByToken(tokenId, org.springframework.data.domain.Limit.of(1))
        ).thenReturn(mutableListOf(emailOnlyToken))
        val tokenService = TokenService(
            tokenRepository,
            Mockito.mock(GroupRepository::class.java),
            Mockito.mock(UserRepository::class.java)
        )

        assertSame(emailOnlyToken, tokenService.validateToken(tokenId))
    }

    @Test
    fun `legacy invitation with a group but no recipient email is rejected`() {
        val tokenId = java.util.UUID.randomUUID()
        val legacyToken = Token().apply {
            token = tokenId
            expiredAt = Instant.now().plusSeconds(60)
            group = Group().apply { id = 12L; name = "Clarinet section" }
        }
        val repository = Mockito.mock(TokenRepository::class.java)
        Mockito.`when`(
            repository.findTokenByToken(tokenId, org.springframework.data.domain.Limit.of(1))
        ).thenReturn(mutableListOf(legacyToken))

        org.junit.jupiter.api.Assertions.assertThrows(com.treintaytres.auth.exceptions.InvalidTokenException::class.java) {
            TokenService(repository, Mockito.mock(GroupRepository::class.java), Mockito.mock(UserRepository::class.java))
                .validateToken(tokenId)
        }
    }

    @Test
    fun `blank invitee email is rejected before storing invitation`() {
        val inviter = User().apply { email = "leader@example.test" }
        val repository = Mockito.mock(TokenRepository::class.java)
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(inviter, null)

        try {
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException::class.java) {
                TokenService(repository, Mockito.mock(GroupRepository::class.java), Mockito.mock(UserRepository::class.java))
                    .generateToken(12L, "  ")
            }
            Mockito.verify(repository, Mockito.never()).save(Mockito.any(Token::class.java))
        } finally {
            SecurityContextHolder.clearContext()
        }
    }

    @Test
    fun `the invitation lock is a transaction scoped advisory lock on the lowercased address`() {
        val lockMethod = TokenRepository::class.java.getDeclaredMethod(
            "lockInvitationFor",
            String::class.java
        )
        val query = lockMethod.getAnnotation(Query::class.java)

        org.junit.jupiter.api.Assertions.assertTrue(query.nativeQuery)
        org.junit.jupiter.api.Assertions.assertTrue(
            query.value.lowercase().contains("pg_advisory_xact_lock(hashtext(lower(:email)))"),
            "the lock must be the transaction-scoped one, keyed on the lowercased address: ${query.value}"
        )
    }

    @Test
    fun `the live invitation finder reads unused invitations by lowercased address`() {
        val finder = TokenRepository::class.java.getDeclaredMethod(
            "findLiveInvitationsByEmail",
            String::class.java,
            org.springframework.data.domain.Limit::class.java
        )
        val query = finder.getAnnotation(Query::class.java).value.lowercase()

        org.junit.jupiter.api.Assertions.assertTrue(query.contains("lower(token.inviteeemail) = lower(:email)"))
        org.junit.jupiter.api.Assertions.assertTrue(query.contains("token.usedat is null"))
    }

    @Test
    fun `issuing an invitation runs in one transaction so the advisory lock outlives the check`() {
        val generateToken = TokenService::class.java.getDeclaredMethod(
            "generateToken",
            Long::class.javaObjectType,
            String::class.java
        )

        org.junit.jupiter.api.Assertions.assertNotNull(
            generateToken.getAnnotation(org.springframework.transaction.annotation.Transactional::class.java),
            "a transaction advisory lock is released with its transaction, so the decision runs in one"
        )
    }

    @Test
    fun `the address is locked before the account and the pending invitation are read`() {
        val repository = Mockito.mock(TokenRepository::class.java)
        val users = Mockito.mock(UserRepository::class.java)
        val groups = Mockito.mock(GroupRepository::class.java)
        val group = Group().apply {
            id = 12L
            name = "Clarinet section"
        }
        Mockito.`when`(groups.findById(group.id)).thenReturn(Optional.of(group))
        Mockito.`when`(users.findByEmail("invitee@example.test"))
            .thenReturn(User().apply { email = "invitee@example.test" })
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(User().apply { email = "leader@example.test" }, null)

        try {
            org.junit.jupiter.api.Assertions.assertThrows(
                com.treintaytres.auth.exceptions.InvalidRequestException::class.java
            ) {
                TokenService(repository, groups, users).generateToken(group.id, "  invitee@example.test ")
            }

            val order = Mockito.inOrder(repository, users)
            order.verify(repository).lockInvitationFor("invitee@example.test")
            order.verify(users).findByEmail("invitee@example.test")
            Mockito.verify(repository, Mockito.never()).save(Mockito.any(Token::class.java))
        } finally {
            SecurityContextHolder.clearContext()
        }
    }
}
