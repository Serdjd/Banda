package com.treintaytres.auth.controllers

import com.treintaytres.auth.dtos.requests.InvitationRequest
import com.treintaytres.auth.dtos.responses.InvitationResponse
import com.treintaytres.auth.services.TokenService
import com.treintaytres.shared.service.MailService
import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.user.models.User
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpStatus
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig
import java.time.Instant
import java.util.UUID

@SpringJUnitConfig(InvitationControllerAuthorizationTest.Config::class)
class InvitationControllerAuthorizationTest {
    @Autowired
    private lateinit var invitationController: InvitationController

    @Autowired
    private lateinit var tokenService: TokenService

    @Autowired
    private lateinit var mailService: RecordingMailService

    @BeforeEach
    fun clearTokenServiceInvocations() {
        Mockito.clearInvocations(tokenService)
        mailService.sentInvitation = null
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `musicians cannot issue invitations`() {
        authenticateAs("ROLE_MUSICIAN")

        assertThrows(AccessDeniedException::class.java) {
            runBlocking {
                invitationController.invite(InvitationRequest("invitee@example.test", 7L))
            }
        }

            Mockito.verify(tokenService, Mockito.never()).generateToken(7L, "invitee@example.test")
    }

    @Test
    fun `admins and group leaders can issue invitations for the selected group`() {
        val response = InvitationResponse(
            token = UUID.randomUUID(),
            inviteeMail = "invitee@example.test",
            groupId = 7L,
            createdBy = "leader@example.test",
            createdAt = Instant.now(),
            expiresAt = Instant.now().plusSeconds(86_400)
        )
        Mockito.`when`(tokenService.generateToken(7L, "invitee@example.test")).thenReturn(response)

        listOf("ROLE_ADMIN", "ROLE_GROUP_LEADER").forEach { authority ->
            authenticateAs(authority)

            val result = runBlocking {
                invitationController.invite(InvitationRequest("invitee@example.test", 7L))
            }

            assertEquals(response, result.body)

            // The mail leaves from a coroutine, so it is awaited, bounded, instead of assumed.
            val deadline = System.currentTimeMillis() + 5_000
            while (mailService.sentInvitation == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
            }
            assertTrue(mailService.sentInvitation != null, "the invitation must be mailed")
            assertEquals("invitee@example.test", mailService.sentInvitation?.inviteeMail)
        }

        Mockito.verify(tokenService, Mockito.times(2)).generateToken(7L, "invitee@example.test")
    }

    @Test
    fun `blank invitee email is rejected before any mail is sent`() {
        Mockito.`when`(tokenService.generateToken(7L, ""))
            .thenThrow(IllegalArgumentException("Invitee email must not be blank"))
        authenticateAs("ROLE_ADMIN")

        // The controller does not build the failure itself: `require(...)` is invalid input and the
        // advice answers it as a 400 with that message as `detail`, which
        // `GlobalExceptionHandlerBindingTest` pins. What this test guards is that nothing is mailed.
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { invitationController.invite(InvitationRequest("   ", 7L)) }
        }

        assertEquals(null, mailService.sentInvitation)
    }

    private fun authenticateAs(authority: String) {
        val principal = User().apply { email = "leader@example.test" }
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            principal,
            null,
            listOf(SimpleGrantedAuthority(authority))
        )
    }

    @Configuration
    @EnableMethodSecurity
    class Config {
        @Bean
        fun mailService() = RecordingMailService()

        @Bean
        fun tokenService(): TokenService = Mockito.mock(TokenService::class.java)

        @Bean
        fun invitationController(
            mailService: MailService,
            tokenService: TokenService
        ) = InvitationController(mailService, tokenService)
    }

    class RecordingMailService : MailService {
        var sentInvitation: InvitationData? = null

        override suspend fun massiveSend(emails: List<String>, subject: String, text: String) = Unit

        override suspend fun send(email: String, subject: String, text: String) = Unit

        override suspend fun sendInvitation(invitationData: InvitationData) {
            delay(50)
            sentInvitation = invitationData
        }
    }
}
