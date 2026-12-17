package com.treintaytres.user.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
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
 * `PUT /members/me/played-instruments`: the member replaces the whole set of instruments they
 * play and, optionally, names which one of them is primary.
 *
 * The member starts with two instruments and a primary that is deliberately not the one with
 * the lowest id, so a response that simply flagged the first entry would fail here. Every
 * refusal is checked on its two sides — the answer and the rows — because a 400 that still
 * stored the change, or a 200 that stored nothing, is exactly the failure the validation
 * before the write exists to prevent.
 */
@SpringBootTest
@Transactional
class MemberPlayedInstrumentsEndpointsTest {

    @Autowired
    private lateinit var controller: MemberProfileController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        section(GROUP_ID, "Sección de Cuerda")

        member(PERSON_WITH_INSTRUMENTS, "Carla Varios Instrumentos", GROUP_ID)

        instrument(INSTRUMENT_A, "Instrumento de prueba A")
        instrument(INSTRUMENT_B, "Instrumento de prueba B")
        instrument(INSTRUMENT_C, "Instrumento de prueba C")
        instrument(INSTRUMENT_INACTIVE, "Instrumento retirado", active = false)

        // Linked in reverse order on purpose: nothing about the link order may show through.
        plays(PERSON_WITH_INSTRUMENTS, INSTRUMENT_B)
        plays(PERSON_WITH_INSTRUMENTS, INSTRUMENT_A)
        primary(PERSON_WITH_INSTRUMENTS, INSTRUMENT_B)

        actor(USER_SELF, "self@played.test", Role.MUSICIAN, PERSON_WITH_INSTRUMENTS)
        actor(USER_WITHOUT_PERSON, "no-person@played.test", Role.MUSICIAN, null)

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
    fun `the set is replaced and the named primary is the one flagged`() {
        authenticateAs(USER_SELF, PERSON_WITH_INSTRUMENTS, Role.MUSICIAN)

        val answered = bodyOf(
            performPut(
                mapOf(
                    "playedInstrumentTypeIds" to listOf(INSTRUMENT_C, INSTRUMENT_A),
                    "primaryPlayedInstrumentTypeId" to INSTRUMENT_C,
                )
            ),
            200
        )

        assertInstruments(
            answered,
            expectedNames = listOf(INSTRUMENT_A to "Instrumento de prueba A", INSTRUMENT_C to "Instrumento de prueba C"),
            primary = INSTRUMENT_C
        )
        assertEquals(
            listOf(INSTRUMENT_A, INSTRUMENT_C),
            storedInstruments(PERSON_WITH_INSTRUMENTS),
            "the set is replaced: the instrument left out is gone from the join table"
        )
        assertEquals(
            INSTRUMENT_C,
            storedPrimary(PERSON_WITH_INSTRUMENTS),
            "the answer must be the stored state, not only a rendered intention"
        )

        // The read route answers the same flag and the same set, so the write is not reported
        // in a shape the profile does not share.
        assertInstruments(
            bodyOf(performGet("/members/me/profile"), 200),
            expectedNames = listOf(INSTRUMENT_A to "Instrumento de prueba A", INSTRUMENT_C to "Instrumento de prueba C"),
            primary = INSTRUMENT_C
        )
    }

    @Test
    fun `omitting the primary keeps the current one when it is still in the new set`() {
        authenticateAs(USER_SELF, PERSON_WITH_INSTRUMENTS, Role.MUSICIAN)

        val answered = bodyOf(
            performPut(mapOf("playedInstrumentTypeIds" to listOf(INSTRUMENT_B, INSTRUMENT_A, INSTRUMENT_C))),
            200
        )

        assertInstruments(
            answered,
            expectedNames = listOf(
                INSTRUMENT_A to "Instrumento de prueba A",
                INSTRUMENT_B to "Instrumento de prueba B",
                INSTRUMENT_C to "Instrumento de prueba C",
            ),
            primary = INSTRUMENT_B
        )
        assertEquals(
            listOf(INSTRUMENT_A, INSTRUMENT_B, INSTRUMENT_C),
            storedInstruments(PERSON_WITH_INSTRUMENTS),
            "the whole requested set is stored, not only what was added"
        )
        assertEquals(
            INSTRUMENT_B,
            storedPrimary(PERSON_WITH_INSTRUMENTS),
            "an omitted primary keeps the stored one while it is still played"
        )
    }

    @Test
    fun `omitting the primary when the old one is dropped picks the lowest id of the new set`() {
        authenticateAs(USER_SELF, PERSON_WITH_INSTRUMENTS, Role.MUSICIAN)

        val answered = bodyOf(
            performPut(mapOf("playedInstrumentTypeIds" to listOf(INSTRUMENT_C, INSTRUMENT_A))),
            200
        )

        assertInstruments(
            answered,
            expectedNames = listOf(INSTRUMENT_A to "Instrumento de prueba A", INSTRUMENT_C to "Instrumento de prueba C"),
            primary = INSTRUMENT_A
        )
        assertEquals(
            listOf(INSTRUMENT_A, INSTRUMENT_C),
            storedInstruments(PERSON_WITH_INSTRUMENTS),
            "the previous primary, which is no longer played, is gone from the join table"
        )
        assertEquals(
            INSTRUMENT_A,
            storedPrimary(PERSON_WITH_INSTRUMENTS),
            "with the old primary dropped, the lowest id of the new set takes over"
        )
    }

    @Test
    fun `a primary outside the requested set is refused and changes nothing`() {
        authenticateAs(USER_SELF, PERSON_WITH_INSTRUMENTS, Role.MUSICIAN)

        val refusal = bodyOf(
            performPut(
                mapOf(
                    "playedInstrumentTypeIds" to listOf(INSTRUMENT_A, INSTRUMENT_C),
                    "primaryPlayedInstrumentTypeId" to INSTRUMENT_B,
                )
            ),
            400
        )

        assertEquals(400, refusal.get("status").asInt())
        assertEquals("Bad Request", refusal.get("title").asText())
        assertEquals(
            "Instrument $INSTRUMENT_B is not one of the requested instruments, " +
                "so it cannot be their primary instrument",
            refusal.get("detail").asText()
        )
        assertEquals(
            "The request is not valid",
            refusal.get("properties").get("description").asText()
        )
        assertEquals(
            listOf(INSTRUMENT_A, INSTRUMENT_B),
            storedInstruments(PERSON_WITH_INSTRUMENTS),
            "a refused write must leave the stored set exactly as it was"
        )
        assertEquals(
            INSTRUMENT_B,
            storedPrimary(PERSON_WITH_INSTRUMENTS),
            "a refused write must leave the stored primary exactly as it was"
        )
    }

    @Test
    fun `an empty or missing instrument list is refused and changes nothing`() {
        authenticateAs(USER_SELF, PERSON_WITH_INSTRUMENTS, Role.MUSICIAN)

        val emptyList = bodyOf(performPut(mapOf("playedInstrumentTypeIds" to emptyList<Long>())), 400)
        assertEquals(400, emptyList.get("status").asInt(), "a set with no instruments names no primary")
        assertEquals(
            "The request must name at least one played instrument type",
            emptyList.get("detail").asText()
        )

        // Both failures happen before any row is written, so the shared transaction is only
        // marked for rollback and the second request still answers.
        val missingList = bodyOf(performPut(emptyMap<String, Any?>()), 400)
        assertEquals(400, missingList.get("status").asInt(), "an absent list is not an empty set to clear")
        assertEquals(
            "The request must name at least one played instrument type",
            missingList.get("detail").asText()
        )

        assertEquals(
            listOf(INSTRUMENT_A, INSTRUMENT_B),
            storedInstruments(PERSON_WITH_INSTRUMENTS),
            "neither refusal touched the join table"
        )
        assertEquals(
            INSTRUMENT_B,
            storedPrimary(PERSON_WITH_INSTRUMENTS),
            "neither refusal touched the primary column"
        )
    }

    @Test
    fun `an unknown or inactive instrument id is refused and changes nothing`() {
        authenticateAs(USER_SELF, PERSON_WITH_INSTRUMENTS, Role.MUSICIAN)

        val unknown = bodyOf(
            performPut(mapOf("playedInstrumentTypeIds" to listOf(INSTRUMENT_A, UNKNOWN_INSTRUMENT))),
            400
        )
        assertEquals(400, unknown.get("status").asInt(), "an id that does not exist is not an instrument")
        assertEquals(
            "Played instrument types do not exist or are not active: $UNKNOWN_INSTRUMENT",
            unknown.get("detail").asText()
        )

        // Same shared-transaction reasoning as the empty-list case: both refusals happen
        // before the write, so the second request still answers.
        val inactive = bodyOf(
            performPut(mapOf("playedInstrumentTypeIds" to listOf(INSTRUMENT_A, INSTRUMENT_INACTIVE))),
            400
        )
        assertEquals(400, inactive.get("status").asInt(), "a retired instrument cannot be added back")
        assertEquals(
            "Played instrument types do not exist or are not active: $INSTRUMENT_INACTIVE",
            inactive.get("detail").asText()
        )

        assertEquals(
            listOf(INSTRUMENT_A, INSTRUMENT_B),
            storedInstruments(PERSON_WITH_INSTRUMENTS),
            "neither refusal touched the join table"
        )
        assertEquals(
            INSTRUMENT_B,
            storedPrimary(PERSON_WITH_INSTRUMENTS),
            "neither refusal touched the primary column"
        )
    }

    @Test
    fun `a caller without a linked member gets the same client error as the other members me routes`() {
        authenticateAs(USER_WITHOUT_PERSON, null, Role.MUSICIAN)

        // The sibling route's refusal, for comparison: the shape must not diverge.
        val reading = bodyOf(performGet("/members/me/profile"), 404)

        // Both failures happen before any row is read or written, so the shared transaction is
        // only marked for rollback and the second request still answers.
        val writing = bodyOf(performPut(mapOf("playedInstrumentTypeIds" to listOf(INSTRUMENT_A))), 404)

        assertEquals(404, writing.get("status").asInt(), "a caller with no member is not a server fault")
        assertEquals(reading.get("title").asText(), writing.get("title").asText())
        assertEquals(
            reading.get("properties").get("description").asText(),
            writing.get("properties").get("description").asText()
        )
        assertEquals(
            "The authenticated user has no member profile, so there is no set of played instruments to update",
            writing.get("detail").asText()
        )
    }

    private fun assertInstruments(profile: JsonNode, expectedNames: List<Pair<Long, String>>, primary: Long?) {
        val instruments = profile.get("playedInstruments")
        assertTrue(instruments.isArray, "the played instruments are a list: $profile")
        assertEquals(
            expectedNames.size,
            instruments.size(),
            "every played instrument is reported and nothing else: $instruments"
        )

        expectedNames.forEachIndexed { index, (id, name) ->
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
            1,
            instruments.count { it.get("primary").asBoolean() },
            "exactly one instrument is flagged: a non-empty set always has a primary"
        )
    }

    private fun performGet(path: String, vararg pathVariables: Any): MvcResult =
        mvc.perform(MockMvcRequestBuilders.get(path, *pathVariables)).andReturn()

    private fun performPut(body: Map<String, Any?>): MvcResult =
        mvc.perform(
            MockMvcRequestBuilders.put("/members/me/played-instruments")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jacksonObjectMapper().writeValueAsString(body))
        ).andReturn()

    private fun storedInstruments(personId: Long): List<Long> = jdbc.query(
        "SELECT played_instrument_type_id FROM person_played_instrument_type " +
            "WHERE person_id = ? ORDER BY played_instrument_type_id",
        { rs, _ -> rs.getLong(1) },
        personId
    )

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
            id, fullName, "600000001", groupId
        )

    private fun instrument(id: Long, name: String, active: Boolean = true) =
        jdbc.update("INSERT INTO played_instrument_type (id, name, active) VALUES (?, ?, ?)", id, name, active)

    private fun plays(personId: Long, instrumentId: Long) =
        jdbc.update(
            "INSERT INTO person_played_instrument_type (person_id, played_instrument_type_id) VALUES (?, ?)",
            personId, instrumentId
        )

    private fun primary(personId: Long, instrumentId: Long) =
        jdbc.update(
            "UPDATE person SET primary_played_instrument_type_id = ? WHERE id = ?",
            instrumentId, personId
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
            email = "user-$userId@played.test"
            this.role = role
            if (personId != null) person = Person().apply { id = personId }
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
    }

    private companion object {
        const val GROUP_ID = 991001L

        const val PERSON_WITH_INSTRUMENTS = 991101L

        const val USER_SELF = 991201L
        const val USER_WITHOUT_PERSON = 991202L

        const val INSTRUMENT_A = 991401L
        const val INSTRUMENT_B = 991402L
        const val INSTRUMENT_C = 991403L
        const val INSTRUMENT_INACTIVE = 991404L

        const val UNKNOWN_INSTRUMENT = 999999L
    }
}
