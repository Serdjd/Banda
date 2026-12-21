package com.treintaytres.auth.controllers

import com.fasterxml.jackson.databind.ObjectMapper
import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.repositories.TokenRepository
import com.treintaytres.auth.services.TokenService
import com.treintaytres.shared.service.MailService
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.GroupRepository
import com.treintaytres.user.repositories.UserRepository
import java.util.Optional
import java.util.UUID
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.http.MediaType
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/**
 * `POST /invite` over the servlet stack, which is where it was broken.
 *
 * The handler used to be `suspend fun`, and a suspending handler needs a reactive-streams
 * `Publisher` on the classpath for Spring MVC to dispatch it. This application has no WebFlux
 * dependency, so every call answered `NoClassDefFoundError: org/reactivestreams/Publisher` as a
 * 500 — before the method body ran, which is why the direct-call tests in
 * `InvitationMailFailureTest` could not see it. Driving the request through MockMvc is the point of
 * this class: if the handler becomes suspending again, these tests fail.
 */
class InvitationEndpointHttpTest {

    private val stored = LinkedHashMap<java.util.UUID, Token>()
    private val mail = RecordingMailService()
    private val users = Mockito.mock(UserRepository::class.java)

    private val activeGroup = Group().apply {
        id = 7L
        name = "Clarinet section"
    }

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun wire() {
        val tokens = Mockito.mock(TokenRepository::class.java) { invocation ->
            when (invocation.method.name) {
                "save" -> invocation.getArgument<Token>(0).also { row ->
                    row.prePersist()
                    stored[row.token] = row
                }
                // A stubbed answer returns null for everything it does not name, and an empty
                // repository answers an empty list.
                "findLiveInvitationsByEmail" -> mutableListOf<Token>()
                else -> null
            }
        }
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findById(activeGroup.id)).thenReturn(Optional.of(activeGroup))
        Mockito.`when`(groups.findById(404L)).thenReturn(Optional.empty())

        mvc = MockMvcBuilders
            .standaloneSetup(InvitationController(mail, TokenService(tokens, groups, users)))
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(MappingJackson2HttpMessageConverter(Jackson2ObjectMapperBuilder.json().build()))
            .build()

        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            User().apply {
                id = 1L
                email = "leader@example.test"
            },
            null,
            emptyList()
        )
    }

    @AfterEach
    fun clear() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `a valid invitation is dispatched and answers 201 with its token`() {
        val result = mvc.perform(
            post("/invite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"inviteeMail":"invitee@example.test","groupId":${activeGroup.id}}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.inviteeMail").value("invitee@example.test"))
            .andExpect(jsonPath("$.groupId").value(activeGroup.id.toInt()))
            .andReturn()

        val answered = ObjectMapper().readTree(result.response.contentAsString).get("token").asText()
        val row = java.util.UUID.fromString(answered)
        assertEquals(row, stored.keys.single(), "the answered token is the stored one")
    }

    @Test
    fun `an invitation without a section is dispatched and answers 201 with no group`() {
        val result = mvc.perform(
            post("/invite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"inviteeMail":"invitee@example.test"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.inviteeMail").value("invitee@example.test"))
            .andReturn()

        val answered = ObjectMapper().readTree(result.response.contentAsString)
        assertEquals(true, answered.get("groupId").isNull, "the answer names no section: $answered")
        val row = stored[UUID.fromString(answered.get("token").asText())]
        assertEquals(null, row?.group, "the stored invitation names no group")
    }

    @Test
    fun `a blank invitee answers the contract 400 with its detail`() {
        mvc.perform(
            post("/invite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"inviteeMail":"   ","groupId":${activeGroup.id}}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail").value("Invitee email must not be blank"))

        assertEquals(0, stored.size, "a rejected invitation stores no token")
    }

    @Test
    fun `an unknown group answers 404 and stores nothing`() {
        mvc.perform(
            post("/invite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"inviteeMail":"invitee@example.test","groupId":404}""")
        )
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))

        assertEquals(0, stored.size)
    }

    @Test
    fun `an address that already has an account answers the contract 400 with its detail`() {
        Mockito.`when`(users.findByEmail("taken@example.test"))
            .thenReturn(User().apply { email = "taken@example.test" })

        mvc.perform(
            post("/invite")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"inviteeMail":"taken@example.test","groupId":${activeGroup.id}}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail").value("An account with email taken@example.test already exists"))

        assertEquals(0, stored.size, "a refused invitation stores no token")
    }

    private fun assertEquals(expected: Any?, actual: Any?, message: String? = null) =
        org.junit.jupiter.api.Assertions.assertEquals(expected, actual, message)

    class RecordingMailService : MailService {
        val sent = mutableListOf<InvitationData>()
        override suspend fun send(email: String, subject: String, text: String) = Unit
        override suspend fun massiveSend(emails: List<String>, subject: String, text: String) = Unit
        override suspend fun sendInvitation(invitationData: InvitationData) {
            sent += invitationData
        }
    }
}
