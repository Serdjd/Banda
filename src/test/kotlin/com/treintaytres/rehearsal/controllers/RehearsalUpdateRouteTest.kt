package com.treintaytres.rehearsal.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.shared.service.MailService
import jakarta.persistence.EntityManager
import java.sql.Timestamp
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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
import org.springframework.http.converter.StringHttpMessageConverter
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional

/**
 * `PUT /rehearsals/{id}` replaces the rehearsal and reconciles the convocation (S4).
 *
 * The owner's rule, verbatim: «Sigue: fila intacta (attendance igual) / Sale: fila borrada (se
 * pierde la marca) / Entra: fila nueva en INVITED / Respuesta: recount de afectados». Every case
 * here is asserted against the stored `person_ensayo` rows as well as the response, because a
 * recount that does not match what was written is worse than no recount at all.
 *
 * The fixture stores both facts per row — the member's answer and the leader's mark — because a
 * row that stays must keep both, not just one of them.
 */
@SpringBootTest
@Transactional
@Import(RehearsalUpdateRouteTest.RecordingMailConfig::class)
class RehearsalUpdateRouteTest {

    @Autowired
    private lateinit var rehearsalController: RehearsalController

    @Autowired
    private lateinit var recordingMail: RecordingMailService

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        recordingMail.reset()

        listOf(
            GROUP_A to "Update Section A",
            GROUP_B to "Update Section B",
            GROUP_C to "Update Section C",
            GROUP_OTHER to "Update Section Other"
        ).forEach { (groupId, name) ->
            jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", groupId, name)
        }
        listOf(
            Triple(MEMBER_A1, "Update Member A1", GROUP_A),
            Triple(MEMBER_A2, "Update Member A2", GROUP_A),
            Triple(MEMBER_B1, "Update Member B1", GROUP_B),
            Triple(MEMBER_C1, "Update Member C1", GROUP_C),
            Triple(ORGANISER_PERSON, "Update Organiser", GROUP_OTHER)
        ).forEach { (personId, fullName, groupId) ->
            jdbc.update(
                "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
                personId, fullName, "600000000", groupId
            )
        }
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'ADMIN', true, ?)",
            ORGANISER_USER, "organiser@update.test", ORGANISER_PERSON
        )
        jdbc.update(
            "INSERT INTO rehearsal_location (id, name, point, active) VALUES (?, ?, null, true)",
            VENUE_A, "Sala A"
        )
        jdbc.update(
            "INSERT INTO rehearsal_location (id, name, point, active) VALUES (?, ?, null, true)",
            VENUE_B, "Sala B"
        )

        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location_id, created_by, state, initial_duration) " +
                "VALUES (?, 'Sectional', 'Original', ?, ?, ?, 'IN_PROGRESS', '01:30:00')",
            REHEARSAL_ID, Timestamp.from(DATE), VENUE_A, ORGANISER_USER
        )
        listOf(GROUP_A, GROUP_B).forEach { groupId ->
            jdbc.update("INSERT INTO ensayo_group (ensayo_id, group_id) VALUES (?, ?)", REHEARSAL_ID, groupId)
        }
        listOf(
            Triple(MEMBER_A1, "CONFIRMED", "ATTENDED"),
            Triple(MEMBER_A2, "INVITED", "PENDING"),
            Triple(MEMBER_B1, "CONFIRMED", "PENDING")
        ).forEach { (personId, response, attendance) ->
            jdbc.update(
                "INSERT INTO person_ensayo (person_id, ensayo_id, response, attendance, register_at) " +
                "VALUES (?, ?, CAST(? AS member_response), CAST(? AS attendance_mark), CAST(? AS timestamptz))",
                personId, REHEARSAL_ID, response, attendance, Timestamp.from(REGISTERED_AT)
            )
        }

        // A rehearsal nobody edits, whose slot is taken.
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location_id, created_by, state, initial_duration) " +
                "VALUES (?, 'Occupied Slot', '', ?, ?, ?, 'SCHEDULED', '01:30:00')",
            OTHER_REHEARSAL_ID, Timestamp.from(OTHER_DATE), VENUE_A, ORGANISER_USER
        )

        mvc = MockMvcBuilders.standaloneSetup(rehearsalController)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                StringHttpMessageConverter(),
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
    fun `editing only the title keeps every mark and reports a full retention`() {
        val before = rows(REHEARSAL_ID)
        val dateBefore = storedDate(REHEARSAL_ID)

        val body = update(REHEARSAL_ID, title = "Renombrado", groups = listOf(GROUP_A, GROUP_B))
            .andExpect(status().isOk)
            .andReturn()

        entityManager.flush()

        val json = body(body)
        assertEquals("Renombrado", json.at("/rehearsal/title").asText())
        assertEquals(3, json.at("/convocation/retained").asInt(), "every convoked person kept their row")
        assertEquals(0, json.at("/convocation/removed").asInt())
        assertEquals(0, json.at("/convocation/invited").asInt())

        assertEquals(before, rows(REHEARSAL_ID), "a rename must not touch a single attendance row")
        assertEquals(
            "IN_PROGRESS",
            jdbc.queryForObject("SELECT state::text FROM ensayo WHERE id = ?", String::class.java, REHEARSAL_ID),
            "the state is not the client's to write through this route"
        )
        assertEquals(
            ORGANISER_USER,
            jdbc.queryForObject("SELECT created_by FROM ensayo WHERE id = ?", Long::class.java, REHEARSAL_ID),
            "and neither is who created the rehearsal"
        )
        assertEquals(dateBefore, storedDate(REHEARSAL_ID), "the slot is what the body said it was")
    }

    @Test
    fun `removing a section deletes its rows and keeps the other marks`() {
        update(REHEARSAL_ID, groups = listOf(GROUP_A))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.convocation.retained").value(2))
            .andExpect(jsonPath("$.convocation.removed").value(1))
            .andExpect(jsonPath("$.convocation.invited").value(0))
        entityManager.flush()

        assertEquals(setOf(MEMBER_A1, MEMBER_A2), rows(REHEARSAL_ID).keys, "the section that left lost its rows")
        assertEquals("ATTENDED", rows(REHEARSAL_ID).getValue(MEMBER_A1).attendance, "a mark that stays is untouched")
        assertEquals("CONFIRMED", rows(REHEARSAL_ID).getValue(MEMBER_A1).response, "and so does the answer beside it")
        assertEquals(setOf(GROUP_A), convokedGroups(REHEARSAL_ID), "and the convocation is rewritten")
    }

    @Test
    fun `adding a section inserts only newcomers in INVITED`() {
        val before = rows(REHEARSAL_ID)

        update(REHEARSAL_ID, groups = listOf(GROUP_A, GROUP_B, GROUP_C))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.convocation.retained").value(3))
            .andExpect(jsonPath("$.convocation.removed").value(0))
            .andExpect(jsonPath("$.convocation.invited").value(1))
        entityManager.flush()

        val after = rows(REHEARSAL_ID)
        assertEquals(before.keys + MEMBER_C1, after.keys, "the newcomer is the only row added")
        after.filterKeys { it in before.keys }.forEach { (personId, row) ->
            assertEquals(before.getValue(personId), row, "person $personId kept both their mark and their register_at")
        }
        assertEquals("INVITED", after.getValue(MEMBER_C1).response, "a newcomer starts as INVITED")
        assertEquals("PENDING", after.getValue(MEMBER_C1).attendance, "with no mark recorded")
        assertEquals(setOf(GROUP_A, GROUP_B, GROUP_C), convokedGroups(REHEARSAL_ID))
    }

    @Test
    fun `the venue is replaced and the rest of the body overwrites its fields`() {
        val body = update(
            REHEARSAL_ID,
            title = "Con sede nueva",
            comment = "Traer partituras",
            groups = listOf(GROUP_A, GROUP_B),
            locationId = VENUE_B
        ).andExpect(status().isOk).andReturn()

        entityManager.flush()

        val json = body(body)
        assertEquals("Con sede nueva", json.at("/rehearsal/title").asText())
        assertEquals("Traer partituras", json.at("/rehearsal/comment").asText())
        assertEquals(VENUE_B, json.at("/rehearsal/location/id").asLong())
        assertEquals("Sala B", json.at("/rehearsal/location/name").asText())
        assertEquals(
            VENUE_B,
            jdbc.queryForObject("SELECT location_id FROM ensayo WHERE id = ?", Long::class.java, REHEARSAL_ID)
        )
    }

    @Test
    fun `saving a rehearsal onto its own date succeeds`() {
        update(REHEARSAL_ID, groups = listOf(GROUP_A, GROUP_B), date = DATE)
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.convocation.retained").value(3))
        entityManager.flush()

        assertEquals(DATE, storedDate(REHEARSAL_ID), "the rehearsal keeps its own slot")
        assertEquals(3, rows(REHEARSAL_ID).size)
    }

    @Test
    fun `saving it onto another rehearsal's slot answers 400 and changes nothing`() {
        val before = rows(REHEARSAL_ID)
        val groupsBefore = convokedGroups(REHEARSAL_ID)
        val titleBefore = jdbc.queryForObject("SELECT title FROM ensayo WHERE id = ?", String::class.java, REHEARSAL_ID)

        update(REHEARSAL_ID, title = "No debería guardarse", groups = listOf(GROUP_A), date = OTHER_DATE)
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.detail").value("An existing rehearsal coincides with the new one."))
        entityManager.flush()

        assertEquals(before, rows(REHEARSAL_ID), "a rejected edit changes no attendance row")
        assertEquals(groupsBefore, convokedGroups(REHEARSAL_ID), "nor the convocation")
        assertEquals(
            titleBefore,
            jdbc.queryForObject("SELECT title FROM ensayo WHERE id = ?", String::class.java, REHEARSAL_ID),
            "nor the rehearsal itself"
        )
        assertEquals(1L, rehearsalCount(OTHER_REHEARSAL_ID), "the rehearsal holding the slot is untouched")
    }

    @Test
    fun `an unknown rehearsal answers 404 and an unknown venue answers 404`() {
        update(UNKNOWN_REHEARSAL, groups = listOf(GROUP_A))
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("Rehearsal with id $UNKNOWN_REHEARSAL not found"))

        val before = rows(REHEARSAL_ID)
        update(REHEARSAL_ID, groups = listOf(GROUP_A), locationId = UNKNOWN_VENUE)
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("Rehearsal location with id $UNKNOWN_VENUE not found"))
        entityManager.flush()

        assertEquals(before, rows(REHEARSAL_ID), "a rejected edit writes nothing")
        assertEquals(setOf(GROUP_A, GROUP_B), convokedGroups(REHEARSAL_ID), "not even the convocation")
    }

    @Test
    fun `an edit notifies nobody`() {
        update(REHEARSAL_ID, groups = listOf(GROUP_A, GROUP_B, GROUP_C)).andExpect(status().isOk)

        runBlocking { delay(500) }

        assertTrue(recordingMail.calls().isEmpty(), "an edit sends no email, unlike a creation")
    }

    @Test
    fun `a musician cannot edit the rehearsal`() {
        authenticateAs("ROLE_MUSICIAN")
        val before = rows(REHEARSAL_ID)

        update(REHEARSAL_ID, title = "No", groups = listOf(GROUP_A))
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.status").value(403))
        entityManager.flush()

        assertEquals(before, rows(REHEARSAL_ID), "a denied edit writes nothing")
        assertEquals(setOf(GROUP_A, GROUP_B), convokedGroups(REHEARSAL_ID))
    }

    private fun update(
        id: Long,
        title: String = "Sectional",
        comment: String = "Original",
        date: Instant = DATE,
        groups: List<Long>,
        locationId: Long? = VENUE_A
    ): ResultActions = mvc.perform(
        put("/rehearsals/$id")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """{"title":"$title","comment":"$comment","date":"$date","duration":"01:30",""" +
                    """"locationId":${locationId ?: "null"},"groupIds":[${groups.joinToString(",")}]}"""
            )
    )

    private fun body(result: MvcResult): JsonNode = jacksonObjectMapper().readTree(result.response.contentAsString)

    private fun rows(rehearsalId: Long): Map<Long, Row> = jdbc.query(
        "SELECT person_id, response::text, attendance::text, register_at FROM person_ensayo WHERE ensayo_id = ? ORDER BY person_id",
        { rs, _ ->
            Row(
                rs.getLong("person_id"),
                rs.getString("response"),
                rs.getString("attendance"),
                rs.getTimestamp("register_at")?.toInstant()
            )
        },
        rehearsalId
    ).associateBy { it.personId }

    private fun convokedGroups(rehearsalId: Long): Set<Long> = jdbc
        .queryForList("SELECT group_id FROM ensayo_group WHERE ensayo_id = ?", Long::class.java, rehearsalId)
        .filterNotNull()
        .toSet()

    private fun storedDate(id: Long): Instant =
        jdbc.queryForObject("SELECT date FROM ensayo WHERE id = ?", Timestamp::class.java, id)!!.toInstant()

    private fun rehearsalCount(id: Long): Long = jdbc.queryForObject(
        "SELECT count(*) FROM ensayo WHERE id = ?",
        Long::class.java,
        id
    )!!

    private fun authenticateAs(role: String) {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            "update-caller",
            null,
            listOf(SimpleGrantedAuthority(role))
        )
    }

    private data class Row(val personId: Long, val response: String, val attendance: String, val registerAt: Instant?)

    class RecordingMailService : MailService {
        private val sent = CopyOnWriteArrayList<List<String>>()

        fun calls(): List<List<String>> = sent.toList()

        fun reset() = sent.clear()

        override suspend fun massiveSend(emails: List<String>, subject: String, text: String) {
            sent += emails
        }

        override suspend fun send(email: String, subject: String, text: String) = Unit
        override suspend fun sendInvitation(invitationData: InvitationData) = Unit
    }

    @TestConfiguration
    class RecordingMailConfig {
        @Bean
        @Primary
        fun recordingMailService() = RecordingMailService()
    }

    private companion object {
        const val GROUP_A = 994_001L
        const val GROUP_B = 994_002L
        const val GROUP_C = 994_003L
        const val GROUP_OTHER = 994_004L

        const val MEMBER_A1 = 994_001L
        const val MEMBER_A2 = 994_002L
        const val MEMBER_B1 = 994_003L
        const val MEMBER_C1 = 994_004L
        const val ORGANISER_PERSON = 994_005L

        const val ORGANISER_USER = 994_009L

        const val VENUE_A = 994_001L
        const val VENUE_B = 994_002L
        const val UNKNOWN_VENUE = 994_999L

        const val REHEARSAL_ID = 994_001L
        const val OTHER_REHEARSAL_ID = 994_002L
        const val UNKNOWN_REHEARSAL = 994_999L

        val DATE: Instant = Instant.parse("2027-06-01T18:00:00Z")
        val OTHER_DATE: Instant = Instant.parse("2027-06-02T18:00:00Z")
        val REGISTERED_AT: Instant = Instant.parse("2027-06-01T17:00:00Z")
    }
}
