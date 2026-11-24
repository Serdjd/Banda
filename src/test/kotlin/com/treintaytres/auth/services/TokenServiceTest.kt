package com.treintaytres.auth.services

import com.treintaytres.auth.models.Token
import com.treintaytres.auth.repositories.TokenRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.GroupRepository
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
        val service = TokenService(tokenRepository, Mockito.mock(GroupRepository::class.java))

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
            val response = TokenService(tokenRepository, groupRepository)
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
    fun `unknown group rejects invitation before saving token`() {
        val inviter = User().apply { email = "leader@example.test" }
        val groupRepository = Mockito.mock(GroupRepository::class.java)
        val tokenRepository = Mockito.mock(TokenRepository::class.java)
        Mockito.`when`(groupRepository.findById(404L)).thenReturn(Optional.empty())
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(inviter, null)

        try {
            val error = org.junit.jupiter.api.Assertions.assertThrows(EntityNotFoundException::class.java) {
                TokenService(tokenRepository, groupRepository).generateToken(404L, "invitee@example.test")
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
                TokenService(tokenRepository, groupRepository).generateToken(group.id, "invitee@example.test")
            }
            Mockito.verify(tokenRepository, Mockito.never()).save(Mockito.any(Token::class.java))
        } finally {
            SecurityContextHolder.clearContext()
        }
    }

    @Test
    fun `legacy invitation token without group is rejected`() {
        val tokenId = java.util.UUID.randomUUID()
        val legacyToken = Token().apply {
            token = tokenId
            expiredAt = java.time.Instant.now().plusSeconds(60)
        }
        val tokenRepository = Mockito.mock(TokenRepository::class.java)
        Mockito.`when`(
            tokenRepository.findTokenByToken(tokenId, org.springframework.data.domain.Limit.of(1))
        ).thenReturn(mutableListOf(legacyToken))
        val tokenService = TokenService(tokenRepository, Mockito.mock(GroupRepository::class.java))

        org.junit.jupiter.api.Assertions.assertThrows(
            com.treintaytres.auth.exceptions.InvalidTokenException::class.java
        ) {
            tokenService.validateToken(tokenId)
        }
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
            TokenService(repository, Mockito.mock(GroupRepository::class.java)).validateToken(tokenId)
        }
    }

    @Test
    fun `blank invitee email is rejected before storing invitation`() {
        val inviter = User().apply { email = "leader@example.test" }
        val repository = Mockito.mock(TokenRepository::class.java)
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(inviter, null)

        try {
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException::class.java) {
                TokenService(repository, Mockito.mock(GroupRepository::class.java))
                    .generateToken(12L, "  ")
            }
            Mockito.verify(repository, Mockito.never()).save(Mockito.any(Token::class.java))
        } finally {
            SecurityContextHolder.clearContext()
        }
    }
}
