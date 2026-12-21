package com.treintaytres.auth.controllers

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.fasterxml.jackson.databind.ObjectMapper
import com.treintaytres.auth.dtos.requests.InvitationRequest
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.repositories.TokenRepository
import com.treintaytres.auth.services.TokenService
import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.shared.service.MailService
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.GroupRepository
import com.treintaytres.user.repositories.UserRepository
import jakarta.persistence.EntityNotFoundException
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import org.springframework.mail.MailSendException
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import java.util.Optional
import java.util.UUID

/**
 * S2: the invitation row is stored before the mail is sent, so a mail outage must leave the
 * token usable and the request answered — the token is the only way to create the account.
 */
class InvitationMailFailureTest {

    private val storedTokens = LinkedHashMap<UUID, Token>()

    private val activeGroup = Group().apply {
        id = 7L
        name = "Clarinet section"
    }

    private val controllerLogger = LoggerFactory.getLogger(InvitationController::class.java) as Logger
    private val logAppender = ListAppender<ILoggingEvent>()

    @BeforeEach
    fun attachLogAppender() {
        logAppender.start()
        controllerLogger.addAppender(logAppender)
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            User().apply { email = "leader@example.test" },
            null
        )
    }

    @AfterEach
    fun detachLogAppender() {
        controllerLogger.detachAppender(logAppender)
        SecurityContextHolder.clearContext()
    }

    private fun tokenService(): TokenService {
        val tokenRepository = Mockito.mock(TokenRepository::class.java) { invocation ->
            when (invocation.method.name) {
                "save" -> invocation.getArgument<Token>(0).also { row ->
                    row.prePersist()
                    storedTokens[row.token] = row
                }
                // A stubbed answer returns null for everything it does not name, and an empty
                // repository answers an empty list.
                "findLiveInvitationsByEmail" -> mutableListOf<Token>()
                else -> null
            }
        }
        val groupRepository = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groupRepository.findById(activeGroup.id)).thenReturn(Optional.of(activeGroup))
        Mockito.`when`(groupRepository.findById(999L)).thenReturn(Optional.empty())
        return TokenService(tokenRepository, groupRepository, Mockito.mock(UserRepository::class.java))
    }

    @Test
    fun `the answer carries the invitation a client needs to sign up`() {
        // A suspend controller cannot be driven through standalone MockMvc without a reactive
        // streams implementation, so the wire shape is pinned by serialising the answered body
        // with the application's Jackson setup.
        val controller = InvitationController(ThrowingMailService(MailSendException("smtp is down")), tokenService())

        val response = runBlocking {
            controller.invite(InvitationRequest("invitee@example.test", activeGroup.id))
        }
        val body = Jackson2ObjectMapperBuilder.json().build<ObjectMapper>()
            .writeValueAsString(requireNotNull(response.body))

        for (field in listOf("token", "inviteeMail", "groupId", "createdAt", "expiresAt")) {
            assertTrue(body.contains("\"$field\":"), "the answer must carry $field: $body")
        }
        assertTrue(body.contains("\"inviteeMail\":\"invitee@example.test\""), "body was $body")
        assertTrue(body.contains("\"groupId\":${activeGroup.id}"), "body was $body")
    }

    @Test
    fun `a failed mail leaves the invitation stored and reachable with 201`() {
        val failure = MailSendException("smtp is down")
        val mailService = ThrowingMailService(failure)
        val controller = InvitationController(mailService, tokenService())

        val response = runBlocking {
            controller.invite(InvitationRequest("  invitee@example.test  ", activeGroup.id))
        }

        assertEquals(HttpStatus.CREATED, response.statusCode)

        val body = requireNotNull(response.body)
        assertEquals("invitee@example.test", body.inviteeMail)
        assertEquals(activeGroup.id, body.groupId)
        val storedToken = requireNotNull(storedTokens[body.token]) { "the answered token must be the stored one" }
        assertEquals(storedToken.createdAt, body.createdAt)
        assertEquals(storedToken.expiredAt, body.expiresAt)
        assertSame(activeGroup, storedToken.group)
        assertNull(storedToken.user, "the invitation must be unused")
        assertNull(storedToken.usedAt, "the invitation must be unused")
        assertFalse(storedToken.isExpired(), "the invitation must not be expired")
        awaitMail { mailService.attempts == 1 }
        assertEquals(1, mailService.attempts, "the mail is sent from a coroutine, so the request does not wait for it")
    }

    @Test
    fun `a failed mail is logged with its cause instead of being swallowed`() {
        val failure = MailSendException("smtp is down")
        val controller = InvitationController(ThrowingMailService(failure), tokenService())

        runBlocking { controller.invite(InvitationRequest("invitee@example.test", activeGroup.id)) }
        awaitMail {
            logAppender.list.any { it.throwableProxy?.className == MailSendException::class.java.name }
        }

        val logged = logAppender.list.filter { it.level.isGreaterOrEqual(Level.WARN) }
        val event = logged.singleOrNull { it.throwableProxy?.className == MailSendException::class.java.name }
            ?: throw AssertionError(
                "the mail failure must be logged with its cause; logged was " +
                    logged.map { it.formattedMessage }
            )
        assertEquals("smtp is down", event.throwableProxy?.message)
        assertTrue(
            event.formattedMessage.contains("invitee@example.test"),
            "the log must name the invitation that could not be emailed: ${event.formattedMessage}"
        )
    }

    @Test
    fun `a delivered mail answers 201 with the same invitation`() {
        val mailService = RecordingMailService()
        val controller = InvitationController(mailService, tokenService())

        val response = runBlocking {
            controller.invite(InvitationRequest("invitee@example.test", activeGroup.id))
        }

        assertEquals(HttpStatus.CREATED, response.statusCode)
        val body = requireNotNull(response.body)
        assertTrue(storedTokens.containsKey(body.token))
        awaitMail { mailService.sentInvitation != null }
        val sent = requireNotNull(mailService.sentInvitation) { "the invitation must be mailed" }
        assertEquals(body.token.toString(), sent.token)
        assertEquals("invitee@example.test", sent.inviteeMail)
        assertSame(activeGroup, requireNotNull(storedTokens[body.token]).group)
    }

    @Test
    fun `an invitation without a section stores no group and still answers its token`() {
        val mailService = RecordingMailService()
        val controller = InvitationController(mailService, tokenService())

        val response = runBlocking {
            controller.invite(InvitationRequest("invitee@example.test"))
        }

        assertEquals(HttpStatus.CREATED, response.statusCode)
        val body = requireNotNull(response.body)
        assertNull(body.groupId, "an invitation that asked only for the email answers no section")
        val storedToken = requireNotNull(storedTokens[body.token]) { "the answered token must be the stored one" }
        assertNull(storedToken.group, "the stored invitation names no group")
        assertEquals("invitee@example.test", body.inviteeMail)
        awaitMail { mailService.sentInvitation != null }
        assertEquals(body.token.toString(), mailService.sentInvitation?.token)
    }

    @Test
    fun `an unknown group still answers entity not found and sends nothing`() {
        val mailService = RecordingMailService()
        val controller = InvitationController(mailService, tokenService())

        val error = assertThrows(EntityNotFoundException::class.java) {
            runBlocking { controller.invite(InvitationRequest("invitee@example.test", 999L)) }
        }

        assertEquals("Group with id 999 not found", error.message)
        assertTrue(storedTokens.isEmpty())
        assertNull(mailService.sentInvitation)
    }

    /**
     * The controller sends the invitation from a coroutine so that a mail outage cannot fail the
     * request, so the assertions wait for it, bounded, instead of assuming it already happened.
     */
    private fun awaitMail(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(10)
        }
        throw AssertionError("the mail was never sent within ${timeoutMs}ms")
    }

    private class ThrowingMailService(private val failure: RuntimeException) : MailService {
        var attempts = 0

        override suspend fun massiveSend(emails: List<String>, subject: String, text: String) = Unit

        override suspend fun send(email: String, subject: String, text: String) = Unit

        override suspend fun sendInvitation(invitationData: InvitationData) {
            attempts++
            throw failure
        }
    }

    private class RecordingMailService : MailService {
        var sentInvitation: InvitationData? = null

        override suspend fun massiveSend(emails: List<String>, subject: String, text: String) = Unit

        override suspend fun send(email: String, subject: String, text: String) = Unit

        override suspend fun sendInvitation(invitationData: InvitationData) {
            sentInvitation = invitationData
        }
    }
}
