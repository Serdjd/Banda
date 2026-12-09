package com.treintaytres.rehearsal.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import jakarta.persistence.EntityManager
import java.sql.Timestamp
import java.time.Instant
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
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
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional

/**
 * `PUT /rehearsals/{id}/state` is the only way the state moves (S5).
 *
 * The owner's answer was «Igual pero con reapertura (corrección)», which is why `FINALIZED` can go
 * back to `IN_PROGRESS`: closing a sheet by mistake must be correctable without deleting the
 * rehearsal and its attendance.
 *
 * Every case asserts the stored state and the stored attendance rows together: a transition that
 * answers 200 after touching `person_ensayo` would be the one failure this route must never have.
 */
@SpringBootTest
@Transactional
class RehearsalStateRouteTest {

    @Autowired
    private lateinit var rehearsalController: RehearsalController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_ID, "State Section")
        listOf(
            MEMBER_A to "State Member A",
            MEMBER_B to "State Member B",
            ORGANISER_PERSON to "State Organiser"
        ).forEach { (personId, fullName) ->
            jdbc.update(
                "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
                personId, fullName, "600000000", GROUP_ID
            )
        }
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'ADMIN', true, ?)",
            ORGANISER_USER, "organiser@state.test", ORGANISER_PERSON
        )

        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, 'Sectional', '', ?, point(0,0), ?, 'SCHEDULED', '01:30:00')",
            REHEARSAL_ID, Timestamp.from(DATE), ORGANISER_USER
        )
        listOf(MEMBER_A to "ATTENDED", MEMBER_B to "PENDING").forEach { (personId, attendance) ->
            jdbc.update(
                "INSERT INTO person_ensayo (person_id, ensayo_id, attendance, register_at) " +
                "VALUES (?, ?, CAST(? AS attendance_mark), CAST(? AS timestamptz))",
                personId, REHEARSAL_ID, attendance, Timestamp.from(REGISTERED_AT)
            )
        }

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
    fun `every allowed edge moves the state`() {
        // SCHEDULED -> IN_PROGRESS -> FINALIZED -> IN_PROGRESS (reopened) -> CANCELLED -> SCHEDULED
        listOf(
            "IN_PROGRESS",
            "FINALIZED",
            "IN_PROGRESS",
            "CANCELLED",
            "SCHEDULED"
        ).forEach { target ->
            changeState(REHEARSAL_ID, target)
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.id").value(REHEARSAL_ID))
                .andExpect(jsonPath("$.state").value(target))
            assertEquals(target, storedState(REHEARSAL_ID), "the edge to $target must be stored")
        }

        // SCHEDULED -> CANCELLED is the other edge out of SCHEDULED.
        changeState(REHEARSAL_ID, "CANCELLED").andExpect(status().isOk)
        assertEquals("CANCELLED", storedState(REHEARSAL_ID))
    }

    @Test
    fun `re-sending the current state is a no-op 200`() {
        val before = rows()

        listOf("SCHEDULED", "SCHEDULED").forEach { state ->
            changeState(REHEARSAL_ID, state)
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.state").value(state))
        }

        assertEquals("SCHEDULED", storedState(REHEARSAL_ID))
        assertEquals(before, rows(), "a no-op transition changes no attendance row")
        assertEquals(
            setOf(MEMBER_A to "ATTENDED", MEMBER_B to "PENDING"),
            before.map { it.key to it.value.attendance }.toSet()
        )
    }

    @Test
    fun `a forbidden edge per state answers 400 and names the allowed targets`() {
        val forbidden = listOf(
            "SCHEDULED" to "FINALIZED" to "SCHEDULED may only become IN_PROGRESS, CANCELLED",
            "IN_PROGRESS" to "SCHEDULED" to "IN_PROGRESS may only become FINALIZED, CANCELLED",
            "FINALIZED" to "CANCELLED" to "FINALIZED may only become IN_PROGRESS",
            "CANCELLED" to "IN_PROGRESS" to "CANCELLED may only become SCHEDULED"
        )

        forbidden.forEach { (edge, allowed) ->
            val (current, requested) = edge
            // The seed is read back by the service through Hibernate, so a state written behind
            // its back has to be flushed first and the context cleared afterwards.
            entityManager.flush()
            jdbc.update("UPDATE ensayo SET state = ?::state WHERE id = ?", current, REHEARSAL_ID)
            entityManager.clear()
            val before = rows()

            changeState(REHEARSAL_ID, requested)
                .andExpect(status().isBadRequest)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(
                    jsonPath("$.detail").value(
                        "Cannot move a rehearsal from $current to $requested; $allowed"
                    )
                )

            assertEquals(current, storedState(REHEARSAL_ID), "a rejected transition must not move the state")
            assertEquals(before, rows(), "and must not touch attendance")
        }
    }

    @Test
    fun `a state change never touches attendance`() {
        val before = rows()

        changeState(REHEARSAL_ID, "IN_PROGRESS").andExpect(status().isOk)
        changeState(REHEARSAL_ID, "FINALIZED").andExpect(status().isOk)
        changeState(REHEARSAL_ID, "IN_PROGRESS").andExpect(status().isOk)

        assertEquals(before, rows(), "no row, no mark and no register_at may change with the state")
    }

    @Test
    fun `a musician cannot move the state`() {
        authenticateAs("ROLE_MUSICIAN")

        changeState(REHEARSAL_ID, "IN_PROGRESS")
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.status").value(403))

        assertEquals("SCHEDULED", storedState(REHEARSAL_ID), "a denied transition leaves the state alone")
    }

    @Test
    fun `an unknown rehearsal answers 404`() {
        changeState(UNKNOWN_ID, "IN_PROGRESS")
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("Rehearsal with id $UNKNOWN_ID not found"))
    }

    private fun changeState(id: Long, state: String): ResultActions = mvc.perform(
        put("/rehearsals/$id/state")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"state":"$state"}""")
    )

    private fun storedState(id: Long): String {
        entityManager.flush()
        return jdbc.queryForObject("SELECT state::text FROM ensayo WHERE id = ?", String::class.java, id)!!
    }

    private fun rows(): Map<Long, Row> {
        entityManager.flush()
        return jdbc.query(
            "SELECT person_id, attendance::text, register_at FROM person_ensayo WHERE ensayo_id = ? ORDER BY person_id",
            { rs, _ ->
                Row(rs.getLong("person_id"), rs.getString("attendance"), rs.getTimestamp("register_at")?.toInstant())
            },
            REHEARSAL_ID
        ).associateBy { it.personId }
    }

    private fun authenticateAs(role: String) {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            "state-caller",
            null,
            listOf(SimpleGrantedAuthority(role))
        )
    }

    private data class Row(val personId: Long, val attendance: String, val registerAt: Instant?)

    private companion object {
        const val GROUP_ID = 995_001L
        const val MEMBER_A = 995_001L
        const val MEMBER_B = 995_002L
        const val ORGANISER_PERSON = 995_003L
        const val ORGANISER_USER = 995_009L

        const val REHEARSAL_ID = 995_001L
        const val UNKNOWN_ID = 995_999L

        val DATE: Instant = Instant.parse("2027-05-01T18:00:00Z")
        val REGISTERED_AT: Instant = Instant.parse("2027-05-01T17:00:00Z")
    }
}
