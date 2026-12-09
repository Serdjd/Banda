package com.treintaytres.rehearsal.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import java.sql.Timestamp
import java.time.Instant
import java.util.TreeSet
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional

/**
 * `GET /rehearsals/{id}` answers the rehearsal in full (S3).
 *
 * The point of the route is that the client can reopen the attendance sheet: `musicians[]` must
 * carry every convoked person with the attendance that person has right now, not the caller's
 * row. The fixture therefore authenticates an organiser whose own person is *not* convoked, so a
 * response built from the caller's row would come back empty or wrong instead of passing.
 */
@SpringBootTest
@Transactional
class RehearsalDetailRouteTest {

    @Autowired
    private lateinit var rehearsalController: RehearsalController

    @Autowired
    private lateinit var jdbc: JdbcTemplate


    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_A, "Detail Section A")
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_B, "Detail Section B")

        listOf(
            Triple(MEMBER_A, "Detalle Miembro A", GROUP_A),
            Triple(MEMBER_B, "Detalle Miembro B", GROUP_A),
            Triple(MEMBER_C, "Detalle Miembro C", GROUP_B),
            Triple(ORGANISER_PERSON, "Detalle Organizador", GROUP_B)
        ).forEach { (personId, fullName, groupId) ->
            jdbc.update(
                "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
                personId, fullName, "600000000", groupId
            )
        }

        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'ADMIN', true, ?)",
            ORGANISER_USER, "organiser@detail.test", ORGANISER_PERSON
        )

        jdbc.update(
            "INSERT INTO rehearsal_location (id, name, point, active) VALUES (?, ?, point(1,2), true)",
            VENUE_ID, "Sala de ensayo"
        )
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location_id, created_by, state, initial_duration) " +
                "VALUES (?, 'Sectional', 'Traer atril', ?, ?, ?, 'IN_PROGRESS', '01:30:00')",
            REHEARSAL_ID, Timestamp.from(DATE), VENUE_ID, ORGANISER_USER
        )
        listOf(GROUP_A, GROUP_B).forEach { groupId ->
            jdbc.update("INSERT INTO ensayo_group (ensayo_id, group_id) VALUES (?, ?)", REHEARSAL_ID, groupId)
        }
        listOf(
            Triple(MEMBER_A, "CONFIRMED" to "ATTENDED", REGISTERED_AT),
            Triple(MEMBER_B, "INVITED" to "PENDING", null),
            Triple(MEMBER_C, "DENIED" to "PENDING", REGISTERED_AT)
        ).forEach { (personId, pair, registerAt) ->
            val (response, attendance) = pair
            jdbc.update(
                "INSERT INTO person_ensayo (person_id, ensayo_id, response, attendance, register_at) " +
                    "VALUES (?, ?, CAST(? AS member_response), CAST(? AS attendance_mark), CAST(? AS timestamptz))",
                personId, REHEARSAL_ID, response, attendance, registerAt?.let { Timestamp.from(it) }
            )
        }

        // A rehearsal with attendance but no convocation: what V3 left behind.
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, 'Pre-convocation', '', ?, point(1,2), ?, 'SCHEDULED', '01:00:00')",
            LEGACY_REHEARSAL_ID, Timestamp.from(LEGACY_DATE), ORGANISER_USER
        )
        jdbc.update(
            "INSERT INTO person_ensayo (person_id, ensayo_id, attendance, register_at) VALUES (?, ?, 'ATTENDED', ?)",
            MEMBER_A, LEGACY_REHEARSAL_ID, Timestamp.from(REGISTERED_AT)
        )

        mvc = MockMvcBuilders.standaloneSetup(rehearsalController)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()

        authenticateAs("ROLE_ADMIN")
    }

    @AfterEach
    fun clearState() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `the detail answers every convoked person with their own attendance`() {
        val body = detail(REHEARSAL_ID)

        assertEquals(
            setOf("id", "title", "comment", "date", "duration", "location", "state", "musicians", "groupIds"),
            fieldNames(body),
            "the detail carries the whole rehearsal and nothing invented"
        )
        assertEquals(REHEARSAL_ID, body.get("id").asLong())
        assertEquals("Sectional", body.get("title").asText())
        assertEquals("Traer atril", body.get("comment").asText())
        assertEquals("IN_PROGRESS", body.get("state").asText())

        val musicians = body.get("musicians").associateBy { it.get("id").asLong() }
        assertEquals(
            mapOf(
                MEMBER_A to ("CONFIRMED" to "ATTENDED"),
                MEMBER_B to ("INVITED" to "PENDING"),
                MEMBER_C to ("DENIED" to "PENDING")
            ),
            musicians.mapValues { it.value.get("response").asText() to it.value.get("attendance").asText() },
            "each convoked person carries their own answer and their own mark, not the caller's"
        )
        musicians.values.forEach { member ->
            assertEquals(
                setOf("id", "name", "response", "attendance"),
                fieldNames(member),
                "a musician carries id, name, the member's answer and the leader's mark"
            )
            assertNotEquals(ORGANISER_PERSON, member.get("id").asLong(), "the caller's row is not the answer")
        }
        assertEquals("Detalle Miembro A", musicians.getValue(MEMBER_A).get("name").asText())
    }

    @Test
    fun `the detail answers the recorded convocation and the venue`() {
        val body = detail(REHEARSAL_ID)

        assertEquals(
            setOf(GROUP_A, GROUP_B),
            body.get("groupIds").map { it.asLong() }.toSet(),
            "groupIds is what ensayo_group records"
        )
        assertEquals(VENUE_ID, body.at("/location/id").asLong())
        assertEquals("Sala de ensayo", body.at("/location/name").asText())
        assertEquals(1.0, body.at("/location/point/x").asDouble())
        assertEquals(2.0, body.at("/location/point/y").asDouble())

        val legacy = detail(LEGACY_REHEARSAL_ID)
        assertEquals(0, legacy.get("groupIds").size(), "a rehearsal that predates the table has no recorded convocation")
        assertTrue(legacy.get("location").isNull, "and no venue, because a point has no name to become one")
    }

    @Test
    fun `an unknown rehearsal answers 404 with a detail`() {
        mvc.perform(get("/rehearsals/$UNKNOWN_ID"))
            .andExpect(status().isNotFound)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.title").value("Not Found"))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("Rehearsal with id $UNKNOWN_ID not found"))
    }

    @Test
    fun `any authenticated user may read the detail`() {
        authenticateAs("ROLE_MUSICIAN")

        mvc.perform(get("/rehearsals/$REHEARSAL_ID"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.musicians.length()").value(3))
    }

    private fun detail(id: Long): JsonNode {
        val result: MvcResult = mvc.perform(get("/rehearsals/$id"))
            .andExpect(status().isOk)
            .andReturn()
        return jacksonObjectMapper().readTree(result.response.contentAsString)
    }

    private fun fieldNames(node: JsonNode): Set<String> {
        val names = TreeSet<String>()
        node.fieldNames().forEachRemaining { names.add(it) }
        return names
    }

    private fun authenticateAs(role: String) {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            "detail-caller",
            null,
            listOf(SimpleGrantedAuthority(role))
        )
    }

    private companion object {
        const val GROUP_A = 992_001L
        const val GROUP_B = 992_002L

        const val MEMBER_A = 992_001L
        const val MEMBER_B = 992_002L
        const val MEMBER_C = 992_003L
        const val ORGANISER_PERSON = 992_004L

        const val ORGANISER_USER = 992_009L

        const val VENUE_ID = 992_001L
        const val REHEARSAL_ID = 992_001L
        const val LEGACY_REHEARSAL_ID = 992_002L
        const val UNKNOWN_ID = 992_999L

        val DATE: Instant = Instant.parse("2027-03-01T18:00:00Z")
        val LEGACY_DATE: Instant = Instant.parse("2027-04-01T18:00:00Z")
        val REGISTERED_AT: Instant = Instant.parse("2027-03-01T17:00:00Z")
    }
}
