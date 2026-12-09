package com.treintaytres.rehearsal.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.shared.service.MailService
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import java.time.Instant
import java.time.LocalTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.context.WebApplicationContext

/**
 * The wire format of `Instant` and `duration` (S6), observed rather than assumed.
 *
 * Every expectation here was read off a response produced by this application's own HTTP stack —
 * the full web context, its converters and its exception handler — because that is what the
 * client receives. A standalone MockMvc with a hand-built mapper answers a different format
 * (epoch numbers and `[1,30]` arrays), which is precisely why this was captured instead of guessed.
 *
 * Observed on 2026-12-09 against this configuration:
 * - `date` is an ISO-8601 instant in UTC with a `Z` and seconds precision: `2026-12-08T20:00:00Z`.
 * - `duration` is written as `HH:mm:ss` — a ninety-minute rehearsal is answered as `01:30:00`, not
 *   `01:30` — and read as a `time without time zone`; the shorter `01:30` is accepted on input.
 * - a request carrying an offset (`+01:00`) is accepted and stored as the same instant, and the
 *   response normalises it back to the `Z` form.
 * - a numeric epoch **is** accepted here: `1796760000` is read as epoch seconds and stored as
 *   `2026-12-08T20:00:00Z`. The documented form is still the string, because that is what the
 *   server answers, but the document records that the epoch form is also accepted rather than
 *   claiming a rejection that does not happen.
 */
@SpringBootTest
@Transactional
@Import(RehearsalWireFormatTest.SilentMailConfig::class)
class RehearsalWireFormatTest {

    @Autowired
    private lateinit var webContext: WebApplicationContext

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var userRepository: UserRepository

    @Autowired
    private lateinit var entityManager: jakarta.persistence.EntityManager

    private lateinit var mvc: MockMvc
    private lateinit var caller: User

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_ID, "Wire Section")
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            MEMBER_ID, "Wire Member", "600000000", GROUP_ID
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'ADMIN', true, ?)",
            ADMIN_USER, "wire-admin@wire.test", MEMBER_ID
        )
        caller = userRepository.findByIdWithPerson(ADMIN_USER)
            ?: throw IllegalStateException("Test seeded no user $ADMIN_USER")
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(caller, null, caller.authorities)

        // Typed explicitly so Kotlin resolves `apply` on the builder instead of the stdlib one.
        val builder: DefaultMockMvcBuilder = MockMvcBuilders.webAppContextSetup(webContext)
        mvc = builder.apply<DefaultMockMvcBuilder>(springSecurity()).build()
    }

    @AfterEach
    fun clearState() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `the ISO UTC form is accepted and answered with the same bytes`() {
        val result = create("\"$ISO_UTC\"")
            .andExpect(status().isOk)
            .andReturn()

        val raw = result.response.contentAsString
        assertTrue(
            raw.contains("\"date\":\"$ISO_UTC\""),
            "the response must carry the documented instant verbatim; it was $raw"
        )
        assertTrue(
            raw.contains("\"duration\":\"$ANSWERED_DURATION\""),
            "the response must carry the duration as HH:mm:ss; it was $raw"
        )

        val body: JsonNode = jacksonObjectMapper().readTree(raw)
        assertEquals(ISO_UTC, body.get("date").asText())
        assertEquals(ANSWERED_DURATION, body.get("duration").asText())
        entityManager.flush()
        assertStored(body.get("id").asLong(), Instant.parse(ISO_UTC), LocalTime.of(1, 30))
    }

    @Test
    fun `the offset form is accepted and stored as the same instant`() {
        val result = create("\"$OFFSET_FORM\"")
            .andExpect(status().isOk)
            .andReturn()

        val body: JsonNode = jacksonObjectMapper().readTree(result.response.contentAsString)
        entityManager.flush()
        assertStored(body.get("id").asLong(), Instant.parse(ISO_UTC), LocalTime.of(1, 30))
        assertEquals(
            ISO_UTC,
            body.get("date").asText(),
            "an accepted offset form is normalised to the same UTC instant in the response"
        )
    }

    /**
     * The epoch form is the one this test cannot decide ahead of time: whether it is accepted is a
     * property of the running configuration. It was observed to be accepted, and read as epoch
     * seconds, so that is what is asserted — and what the document records.
     */
    @Test
    fun `a numeric epoch is observed`() {
        val result = create(EPOCH_SECONDS)
            .andExpect(status().isOk)
            .andReturn()

        val body: JsonNode = jacksonObjectMapper().readTree(result.response.contentAsString)
        entityManager.flush()
        assertStored(body.get("id").asLong(), Instant.parse(ISO_UTC), LocalTime.of(1, 30))
    }

    private fun create(dateJson: String): ResultActions = mvc.perform(
        post("/rehearsals")
            .with(authentication(UsernamePasswordAuthenticationToken(caller, null, caller.authorities)))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """{"title":"Wire","comment":"","date":$dateJson,"duration":"$SENT_DURATION","groupIds":[]}"""
            )
    )

    private fun assertStored(id: Long, date: Instant, duration: LocalTime) {
        val row = jdbc.queryForMap("SELECT date, initial_duration FROM ensayo WHERE id = ?", id)
        assertEquals(date, (row["date"] as java.sql.Timestamp).toInstant(), "the accepted instant is what is stored")
        assertEquals(duration, (row["initial_duration"] as java.sql.Time).toLocalTime(), "the duration is stored as a time")
    }

    private fun rehearsalCount(): Long =
        jdbc.queryForObject("SELECT count(*) FROM ensayo", Long::class.java)!!

    class SilentMailService : MailService {
        override suspend fun massiveSend(emails: List<String>, subject: String, text: String) = Unit
        override suspend fun send(email: String, subject: String, text: String) = Unit
        override suspend fun sendInvitation(invitationData: InvitationData) = Unit
    }

    @TestConfiguration
    class SilentMailConfig {
        @Bean
        @Primary
        fun silentMailService() = SilentMailService()
    }

    private companion object {
        const val GROUP_ID = 993_001L
        const val MEMBER_ID = 993_001L
        const val ADMIN_USER = 993_009L

        const val ISO_UTC = "2026-12-08T20:00:00Z"
        const val OFFSET_FORM = "2026-12-08T21:00:00+01:00"
        const val SENT_DURATION = "01:30"
        const val ANSWERED_DURATION = "01:30:00"
        const val EPOCH_SECONDS = "1796760000"
    }
}
