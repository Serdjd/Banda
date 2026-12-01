package com.treintaytres.user.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional

/**
 * `PUT /members/me/primary-instrument` (S10): the member names one of the instruments they
 * play as their primary, or clears it.
 *
 * The member plays two instruments, and the one chosen as primary is deliberately not the
 * one with the lowest id: the profile sorts by name and the flag comes from the column, so a
 * response that simply flagged the first entry would fail here.
 *
 * The refused write is checked on its two sides — the answer and the row — because a 400
 * that still stored the value, or a 200 that stored nothing, is exactly the failure the
 * service check exists to prevent.
 */
@SpringBootTest
@Transactional
class MemberPrimaryInstrumentEndpointsTest {

    @Autowired
    private lateinit var controller: MemberProfileController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        section(GROUP_ID, "Sección de Cuerda")

        member(PERSON_WITH_INSTRUMENTS, "Ana Dos Instrumentos", GROUP_ID)
        member(PERSON_WITHOUT_INSTRUMENTS, "Beto Sin Instrumentos", GROUP_ID)

        instrument(INSTRUMENT_A, "Instrumento de prueba A")
        instrument(INSTRUMENT_B, "Instrumento de prueba B")
        instrument(INSTRUMENT_NOT_PLAYED, "Instrumento de prueba C")

        // Linked in reverse alphabetical order on purpose: nothing about the link order may
        // show through, and the id order (A before B) must not decide the flag either.
        plays(PERSON_WITH_INSTRUMENTS, INSTRUMENT_B)
        plays(PERSON_WITH_INSTRUMENTS, INSTRUMENT_A)

        actor(USER_SELF, "self@primary.test", Role.MUSICIAN, PERSON_WITH_INSTRUMENTS)
        actor(USER_NO_INSTRUMENTS, "empty@primary.test", Role.MUSICIAN, PERSON_WITHOUT_INSTRUMENTS)
        actor(USER_WITHOUT_PERSON, "no-person@primary.test", Role.MUSICIAN, null)

        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `a member names an instrument they play and only that one is reported as primary`() {
        authenticateAs(USER_SELF, PERSON_WITH_INSTRUMENTS, Role.MUSICIAN)

        val answered = bodyOf(performPut(mapOf("playedInstrumentTypeId" to INSTRUMENT_B)), 200)

        assertInstruments(answered, primary = INSTRUMENT_B)
        assertEquals(
            INSTRUMENT_B,
            storedPrimary(PERSON_WITH_INSTRUMENTS),
            "the answer must be the stored state, not only a rendered intention"
        )

        // The read route answers the same flag, so the write is not reported in a shape the
        // profile does not share.
        assertInstruments(bodyOf(performGet("/members/me/profile"), 200), primary = INSTRUMENT_B)
    }

    @Test
    fun `naming an instrument the member does not play is refused and changes nothing`() {
        authenticateAs(USER_SELF, PERSON_WITH_INSTRUMENTS, Role.MUSICIAN)
        bodyOf(performPut(mapOf("playedInstrumentTypeId" to INSTRUMENT_B)), 200)

        val refusal = bodyOf(performPut(mapOf("playedInstrumentTypeId" to INSTRUMENT_NOT_PLAYED)), 400)

        assertEquals(400, refusal.get("status").asInt())
        assertEquals("Bad Request", refusal.get("title").asText())
        assertEquals(
            "Instrument $INSTRUMENT_NOT_PLAYED is not one of the instruments the member plays, " +
                "so it cannot be their primary instrument",
            refusal.get("detail").asText()
        )
        assertEquals(
            "The request is not valid",
            refusal.get("properties").get("description").asText()
        )
        assertEquals(
            INSTRUMENT_B,
            storedPrimary(PERSON_WITH_INSTRUMENTS),
            "a refused write must leave the stored primary exactly as it was"
        )
        assertInstruments(bodyOf(performGet("/members/me/profile"), 200), primary = INSTRUMENT_B)
    }

    @Test
    fun `an instrument id that does not exist is refused like one the member does not play`() {
        authenticateAs(USER_SELF, PERSON_WITH_INSTRUMENTS, Role.MUSICIAN)

        val refusal = bodyOf(performPut(mapOf("playedInstrumentTypeId" to UNKNOWN_INSTRUMENT)), 400)

        assertEquals(400, refusal.get("status").asInt(), "there is no primary instrument to be found")
        assertEquals(
            "Instrument $UNKNOWN_INSTRUMENT is not one of the instruments the member plays, " +
                "so it cannot be their primary instrument",
            refusal.get("detail").asText()
        )
        assertNull(storedPrimary(PERSON_WITH_INSTRUMENTS), "nothing was stored")
    }

    @Test
    fun `an empty instrument list leaves nothing to name as primary`() {
        authenticateAs(USER_NO_INSTRUMENTS, PERSON_WITHOUT_INSTRUMENTS, Role.MUSICIAN)

        val refusal = bodyOf(performPut(mapOf("playedInstrumentTypeId" to INSTRUMENT_A)), 400)

        assertEquals(400, refusal.get("status").asInt(), "a member who plays nothing has no primary")
        assertNull(storedPrimary(PERSON_WITHOUT_INSTRUMENTS), "nothing was stored")
    }

    @Test
    fun `clearing the primary leaves every played instrument flagged false`() {
        authenticateAs(USER_SELF, PERSON_WITH_INSTRUMENTS, Role.MUSICIAN)
        bodyOf(performPut(mapOf("playedInstrumentTypeId" to INSTRUMENT_B)), 200)

        val cleared = bodyOf(performPut(mapOf("playedInstrumentTypeId" to null)), 200)

        assertInstruments(cleared, primary = null)
        assertNull(storedPrimary(PERSON_WITH_INSTRUMENTS), "clearing is stored as NULL, not as a second flag")
    }

    @Test
    fun `a caller without a linked member gets the same client error as the other members me routes`() {
        authenticateAs(USER_WITHOUT_PERSON, null, Role.MUSICIAN)

        // The sibling route's refusal, for comparison: the shape must not diverge.
        val reading = bodyOf(performGet("/members/me/profile"), 404)

        // Both failures happen before any row is read or written, so the shared transaction is
        // only marked for rollback and the second request still answers.
        val writing = bodyOf(performPut(mapOf("playedInstrumentTypeId" to INSTRUMENT_A)), 404)

        assertEquals(404, writing.get("status").asInt(), "a caller with no member is not a server fault")
        assertEquals(reading.get("title").asText(), writing.get("title").asText())
        assertEquals(
            reading.get("properties").get("description").asText(),
            writing.get("properties").get("description").asText()
        )
        assertEquals(
            "The authenticated user has no member profile, so there is no primary instrument to set",
            writing.get("detail").asText()
        )
    }

    private fun assertInstruments(profile: JsonNode, primary: Long?) {
        val instruments = profile.get("playedInstruments")
        assertTrue(instruments.isArray, "the played instruments are a list: $profile")
        assertEquals(2, instruments.size(), "both played instruments are reported: $instruments")

        val expected = listOf(
            INSTRUMENT_A to "Instrumento de prueba A",
            INSTRUMENT_B to "Instrumento de prueba B",
        )
        expected.forEachIndexed { index, (id, name) ->
            val entry = instruments.get(index)
            assertEquals(id, entry.get("id").asLong(), "entry $index carries its id: $entry")
            assertEquals(name, entry.get("name").asText(), "entry $index is sorted by name: $entry")
            assertEquals(
                id == primary,
                entry.get("primary").asBoolean(),
                "entry $index (id $id) is primary only when it is the chosen one: $entry"
            )
        }

        assertEquals(
            if (primary == null) 0 else 1,
            instruments.count { it.get("primary").asBoolean() },
            "exactly one instrument is flagged when a primary is named, none when it is cleared"
        )
    }

    private fun performGet(path: String, vararg pathVariables: Any): MvcResult =
        mvc.perform(MockMvcRequestBuilders.get(path, *pathVariables)).andReturn()

    private fun performPut(body: Map<String, Long?>): MvcResult =
        mvc.perform(
            MockMvcRequestBuilders.put("/members/me/primary-instrument")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jacksonObjectMapper().writeValueAsString(body))
        ).andReturn()

    private fun storedPrimary(personId: Long): Long? = jdbc.query(
        "SELECT primary_played_instrument_type_id FROM person WHERE id = ?",
        { rs, _ -> rs.getObject(1) as Long? },
        personId
    ).single()

    private fun bodyOf(result: MvcResult, expectedStatus: Int): JsonNode {
        assertEquals(expectedStatus, result.response.status, result.response.contentAsString)
        if (expectedStatus >= 400) {
            assertEquals(
                MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                result.response.contentType,
                "every refusal keeps the handler's problem-detail shape"
            )
        }
        return jacksonObjectMapper().readTree(result.response.contentAsString)
    }

    private fun section(id: Long, name: String) =
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", id, name)

    private fun member(id: Long, fullName: String, groupId: Long) =
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            id, fullName, "600000000", groupId
        )

    private fun instrument(id: Long, name: String) =
        jdbc.update("INSERT INTO played_instrument_type (id, name, active) VALUES (?, ?, true)", id, name)

    private fun plays(personId: Long, instrumentId: Long) =
        jdbc.update(
            "INSERT INTO person_played_instrument_type (person_id, played_instrument_type_id) VALUES (?, ?)",
            personId, instrumentId
        )

    private fun actor(userId: Long, email: String, role: Role, personId: Long?) =
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST(? AS role), true, ?)",
            userId, email, role.name, personId
        )

    private fun authenticateAs(userId: Long, personId: Long?, role: Role) {
        val user = User().apply {
            id = userId
            email = "user-$userId@primary.test"
            this.role = role
            if (personId != null) person = Person().apply { id = personId }
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
    }

    private companion object {
        const val GROUP_ID = 990001L

        const val PERSON_WITH_INSTRUMENTS = 990101L
        const val PERSON_WITHOUT_INSTRUMENTS = 990102L

        const val USER_SELF = 990201L
        const val USER_NO_INSTRUMENTS = 990202L
        const val USER_WITHOUT_PERSON = 990203L

        const val INSTRUMENT_A = 990401L
        const val INSTRUMENT_B = 990402L
        const val INSTRUMENT_NOT_PLAYED = 990403L

        const val UNKNOWN_INSTRUMENT = 999999L
    }
}
