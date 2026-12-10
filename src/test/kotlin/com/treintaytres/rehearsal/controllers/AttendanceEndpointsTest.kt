package com.treintaytres.rehearsal.controllers

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.rehearsal.dtos.requests.AttendanceResponseRequestDto
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.models.MemberResponse
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.http.converter.StringHttpMessageConverter
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.HttpRequestMethodNotSupportedException
import org.springframework.web.context.WebApplicationContext
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.sql.Timestamp
import java.time.Instant
import kotlin.reflect.full.primaryConstructor

/**
 * The two routes a rehearsal has, and the boundary between the two facts they write (S8).
 *
 * A member answers for their own row through `PUT /rehearsals/{id}/response`, sending
 * `INVITED`, `CONFIRMED` or `DENIED`; withdrawing an answer is an answer. The organiser records
 * what happened through `PUT /rehearsals/{id}/attendance`, one entry per `personId`, sending
 * `PENDING`, `ATTENDED` or `MISSES`; `PENDING` clears a mark. Each route writes its own column,
 * so marking somebody never erases their answer and answering never erases their mark.
 *
 * Every rejection here is asserted together with the stored rows: a route that answers 400
 * after having written half of a batch is still broken, so each case proves that nothing
 * changed as well as what the client received.
 */
@SpringBootTest
@Transactional
class AttendanceEndpointsTest {

    @Autowired
    private lateinit var attendanceController: PersonRehearsalController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var userRepository: UserRepository

    @Autowired
    private lateinit var entityManager: EntityManager

    @Autowired
    private lateinit var handlerMapping: RequestMappingHandlerMapping

    @Autowired
    private lateinit var webContext: WebApplicationContext


    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_ID, "Attendance Section")
        jdbc.update(
            "INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)",
            OTHER_GROUP_ID,
            "Another Section"
        )
        listOf(
            Triple(ACTOR_PERSON, "Actor Leader", GROUP_ID),
            Triple(MEMBER_A, "Member A", GROUP_ID),
            Triple(MEMBER_B, "Member B", GROUP_ID),
            Triple(MEMBER_C, "Member C", GROUP_ID),
            Triple(MEMBER_OUTSIDE, "Member Outside", OTHER_GROUP_ID)
        ).forEach { (personId, fullName, groupId) ->
            jdbc.update(
                "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
                personId, fullName, "600000000", groupId
            )
        }

        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'ADMIN', true, ?)",
            ADMIN_USER, "actor@attendance.test", ACTOR_PERSON
        )
        listOf(
            Triple(MUSICIAN_USER, "member-a@attendance.test", MEMBER_A),
            Triple(OUTSIDER_USER, "outsider@attendance.test", MEMBER_OUTSIDE),
            // A login without a person: it holds no attendance because attendance is keyed by person.
            Triple(NO_PERSON_USER, "no-person@attendance.test", null)
        ).forEach { (userId, email, personId) ->
            jdbc.update(
                "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                    "VALUES (?, ?, 'secret', now(), now(), 'MUSICIAN', true, ?)",
                userId, email, personId
            )
        }

        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, 'Sectional', '', now(), point(0,0), ?, 'SCHEDULED', '01:00:00')",
            REHEARSAL_ID, ADMIN_USER
        )
        listOf(ACTOR_PERSON, MEMBER_A, MEMBER_B, MEMBER_C).forEach { personId ->
            jdbc.update(
                "INSERT INTO person_ensayo (person_id, ensayo_id, response, attendance, register_at) " +
                    "VALUES (?, ?, 'INVITED', 'PENDING', ?)",
                personId, REHEARSAL_ID, Timestamp.from(REGISTERED_AT)
            )
        }

        mvc = MockMvcBuilders.standaloneSetup(attendanceController)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                StringHttpMessageConverter(),
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `a member confirming changes only their own row`() {
        authenticateAs(MUSICIAN_USER)

        respond(REHEARSAL_ID, MemberResponse.CONFIRMED).andExpect(status().isOk)
        flushWrites()

        val rows = rows()
        assertEquals(CONVOKED_PERSONS, rows.keys, "answering must not add or remove rows")
        assertEquals(MemberResponse.CONFIRMED.name, rows.getValue(MEMBER_A).response)
        CONVOKED_PERSONS.filterNot { it == MEMBER_A }.forEach { personId ->
            assertEquals(MemberResponse.INVITED.name, rows.getValue(personId).response, "person $personId must be untouched")
        }
        rows.values.forEach { row ->
            assertEquals(REGISTERED_AT, row.registerAt, "answering must not rewrite register_at")
            assertEquals(Attendance.PENDING.name, row.attendance, "answering must not write the leader's mark")
        }
    }

    @Test
    fun `a member denying overwrites their own confirmation`() {
        authenticateAs(MUSICIAN_USER)

        respond(REHEARSAL_ID, MemberResponse.CONFIRMED).andExpect(status().isOk)
        respond(REHEARSAL_ID, MemberResponse.DENIED).andExpect(status().isOk)
        flushWrites()

        val rows = rows()
        assertEquals(CONVOKED_PERSONS, rows.keys)
        assertEquals(MemberResponse.DENIED.name, rows.getValue(MEMBER_A).response, "DENIED must overwrite CONFIRMED")
        CONVOKED_PERSONS.filterNot { it == MEMBER_A }.forEach { personId ->
            assertEquals(MemberResponse.INVITED.name, rows.getValue(personId).response, "person $personId must be untouched")
        }
        rows.values.forEach { assertEquals(REGISTERED_AT, it.registerAt) }
    }

    @Test
    fun `a member may withdraw their answer back to INVITED`() {
        authenticateAs(MUSICIAN_USER)

        respond(REHEARSAL_ID, MemberResponse.CONFIRMED).andExpect(status().isOk)
        respond(REHEARSAL_ID, MemberResponse.INVITED).andExpect(status().isOk)
        flushWrites()

        assertEquals(
            MemberResponse.INVITED.name,
            rows().getValue(MEMBER_A).response,
            "withdrawing an answer is an answer, and the route accepts it"
        )
    }

    @Test
    fun `an answer the member cannot give is refused and no row changes`() {
        authenticateAs(MUSICIAN_USER)
        val before = rows()

        // `ATTENDED` and `MISSES` are the leader's marks: they are not values of the answer, so
        // the request is unreadable rather than quietly stored.
        rawRespond(REHEARSAL_ID, """{"response":"ATTENDED"}""")
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(400))

        // A client still sending the old field name is refused too: silence would report a
        // stored answer that was never written.
        rawRespond(REHEARSAL_ID, """{"attendance":"CONFIRMED"}""")
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))

        assertEquals(before, rows(), "a rejected answer must change no row")
    }

    @Test
    fun `an answer cannot name another person`() {
        // The body has no field for a person, so there is no value that could redirect the
        // write: the row is always the caller's. Pinned on the DTO because the absence of a
        // field is the guarantee, not the handling of a field that does not exist.
        assertEquals(
            listOf("response"),
            AttendanceResponseRequestDto::class.primaryConstructor!!.parameters.map { it.name },
            "the answer body names the answer and nothing else"
        )

        authenticateAs(MUSICIAN_USER)
        respond(REHEARSAL_ID, MemberResponse.DENIED).andExpect(status().isOk)
        flushWrites()

        val rows = rows()
        assertEquals(MemberResponse.DENIED.name, rows.getValue(MEMBER_A).response)
        CONVOKED_PERSONS.filterNot { it == MEMBER_A }.forEach { personId ->
            assertEquals(MemberResponse.INVITED.name, rows.getValue(personId).response, "person $personId must be untouched")
        }
    }

    @Test
    fun `a caller with no linked person is rejected with a clear 4xx instead of a 500`() {
        authenticateAs(NO_PERSON_USER)
        val before = rows()
        val storedBefore = count("person_ensayo")

        respond(REHEARSAL_ID, MemberResponse.CONFIRMED)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(
                jsonPath("$.detail").value(
                    "The authenticated user has no linked person, so there is no attendance to answer for"
                )
            )

        assertEquals(before, rows(), "a caller without a person changes no row")
        assertEquals(storedBefore, count("person_ensayo"), "a caller without a person creates no row")
    }

    @Test
    fun `responding to a rehearsal the caller is not convoked to returns 404 and creates nothing`() {
        authenticateAs(OUTSIDER_USER)
        val before = rows()
        val storedBefore = count("person_ensayo")

        respond(REHEARSAL_ID, MemberResponse.CONFIRMED)
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.title").value("Not Found"))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("Person $MEMBER_OUTSIDE is not convoked to rehearsal $REHEARSAL_ID"))

        assertEquals(before, rows(), "an unconvoked caller changes no row")
        assertEquals(storedBefore, count("person_ensayo"), "an unconvoked caller creates no row")
    }

    @Test
    fun `an admin marking two members changes exactly those two rows and not the actor's`() {
        authenticateAs(ADMIN_USER)
        val before = rows()

        mark(REHEARSAL_ID, MEMBER_A to Attendance.ATTENDED, MEMBER_B to Attendance.MISSES)
            .andExpect(status().isOk)
        flushWrites()

        val rows = rows()
        assertEquals(before.keys, rows.keys, "marking must not add or remove rows")
        assertEquals(Attendance.ATTENDED.name, rows.getValue(MEMBER_A).attendance)
        assertEquals(Attendance.MISSES.name, rows.getValue(MEMBER_B).attendance)
        assertEquals(Attendance.PENDING.name, rows.getValue(ACTOR_PERSON).attendance, "the actor's row must be untouched")
        assertEquals(Attendance.PENDING.name, rows.getValue(MEMBER_C).attendance, "an unsubmitted member must be untouched")
        rows.values.forEach { row ->
            assertEquals(REGISTERED_AT, row.registerAt, "marking must not rewrite register_at")
            assertEquals(MemberResponse.INVITED.name, row.response, "marking must not write the member's answer")
        }
    }

    @Test
    fun `a musician cannot record the batch and no row changes`() {
        authenticateAs(MUSICIAN_USER)
        val before = rows()

        mark(REHEARSAL_ID, MEMBER_A to Attendance.ATTENDED, MEMBER_B to Attendance.MISSES)
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.title").value("Forbidden"))
            .andExpect(jsonPath("$.status").value(403))
            .andExpect(jsonPath("$.detail").isNotEmpty)

        assertEquals(before, rows(), "a denied batch must change no row")
    }

    @Test
    fun `the batch route does not answer on a member's behalf`() {
        authenticateAs(ADMIN_USER)
        val before = rows()

        // The answer is not part of the mark's vocabulary, so a batch carrying one is
        // unreadable: the leader cannot state what a member said they would do.
        listOf("INVITED", "CONFIRMED", "DENIED").forEach { value ->
            rawMark(REHEARSAL_ID, """{"personId":$MEMBER_A,"attendance":"$value"}""")
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.status").value(400))
        }

        assertEquals(before, rows(), "a rejected batch must change no row")
    }

    @Test
    fun `a person who is not convoked is named and nothing is written`() {
        authenticateAs(ADMIN_USER)
        val before = rows()
        val storedBefore = count("person_ensayo")

        mark(
            REHEARSAL_ID,
            MEMBER_A to Attendance.ATTENDED,
            MEMBER_OUTSIDE to Attendance.MISSES,
            UNKNOWN_PERSON to Attendance.ATTENDED
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(
                jsonPath("$.detail").value(
                    "Persons $MEMBER_OUTSIDE, $UNKNOWN_PERSON are not convoked to rehearsal $REHEARSAL_ID"
                )
            )

        assertEquals(before, rows(), "a rejected batch must change no row, the convoked member's included")
        assertEquals(storedBefore, count("person_ensayo"), "a rejected batch must create no row")
    }

    @Test
    fun `an empty batch is rejected instead of reporting a marking that never happened`() {
        authenticateAs(ADMIN_USER)
        val before = rows()

        mark(REHEARSAL_ID)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.detail").value("No attendance was submitted"))

        assertEquals(before, rows(), "an empty batch must change no row")
    }

    @Test
    fun `a convoked person named twice in one batch is rejected`() {
        authenticateAs(ADMIN_USER)
        val before = rows()

        mark(REHEARSAL_ID, MEMBER_A to Attendance.ATTENDED, MEMBER_A to Attendance.MISSES)
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.detail").value("Person id $MEMBER_A submitted more than once"))

        assertEquals(before, rows(), "a contradictory batch must change no row")
    }

    @Test
    fun `an unknown rehearsal is reported instead of silently succeeding`() {
        authenticateAs(ADMIN_USER)
        val storedBefore = count("person_ensayo")

        mark(UNKNOWN_REHEARSAL, MEMBER_A to Attendance.ATTENDED)
            .andExpect(status().isNotFound)
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("Rehearsal with id $UNKNOWN_REHEARSAL not found"))

        assertEquals(storedBefore, count("person_ensayo"))
    }

    @Test
    fun `attendance is writable through the two new routes and no other`() {
        assertTrue(isMapped("PUT", "/rehearsals/$REHEARSAL_ID/attendance"), "the batch route must be mapped")
        assertTrue(isMapped("PUT", "/rehearsals/$REHEARSAL_ID/response"), "the member route must be mapped")

        assertFalse(isMapped("PUT", "/rehearsals/users/takeAttendance"), "the old batch route must be gone")

        // `PUT /rehearsals/users` does resolve now, because `PUT /rehearsals/{id}` (the edit route)
        // accepts "users" as a path variable. What must not resolve is the old self-response
        // operation: the path now lands on the edit handler, and nothing answers attendance there.
        val usersHandler = handlerAt("PUT", "/rehearsals/users")
        assertEquals(
            "update",
            usersHandler?.method?.name,
            "the path resolves to the edit route, never to a self-response operation"
        )
        assertEquals(RehearsalController::class.java, usersHandler?.beanType)
    }

    private fun respond(rehearsalId: Long, response: MemberResponse): ResultActions =
        rawRespond(rehearsalId, """{"response":"${response.name}"}""")

    private fun rawRespond(rehearsalId: Long, body: String): ResultActions = mvc.perform(
        put("/rehearsals/$rehearsalId/response")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body)
    )

    private fun rawMark(rehearsalId: Long, body: String): ResultActions = mvc.perform(
        put("/rehearsals/$rehearsalId/attendance")
            .contentType(MediaType.APPLICATION_JSON)
            .content("[$body]")
    )

    private fun mark(rehearsalId: Long, vararg entries: Pair<Long, Attendance>): ResultActions = mvc.perform(
        put("/rehearsals/$rehearsalId/attendance")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                entries.joinToString(prefix = "[", postfix = "]") { (personId, attendance) ->
                    """{"personId":$personId,"attendance":"${attendance.name}"}"""
                }
            )
    )

    private fun authenticateAs(userId: Long) {
        val user: User = userRepository.findByIdWithPerson(userId)
            ?: throw IllegalStateException("Test seeded no user $userId")
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            user,
            null,
            user.authorities
        )
    }

    private fun flushWrites() = entityManager.flush()

    /**
     * A path that exists only under another HTTP method is not mapped for this one, which is
     * what the handler mapping reports as an unsupported-method exception.
     */
    private fun handlerAt(method: String, path: String) =
        handlerMapping.getHandler(MockHttpServletRequest(webContext.servletContext, method, path))?.handler
            as? org.springframework.web.method.HandlerMethod

    private fun isMapped(method: String, path: String): Boolean = try {
        handlerMapping.getHandler(MockHttpServletRequest(webContext.servletContext, method, path)) != null
    } catch (ex: HttpRequestMethodNotSupportedException) {
        false
    }

    private fun rows(): Map<Long, Row> = jdbc.query(
        "SELECT person_id, response::text, attendance::text, register_at FROM person_ensayo " +
            "WHERE ensayo_id = ? ORDER BY person_id",
        { rs, _ ->
            Row(
                rs.getLong("person_id"),
                rs.getString("response"),
                rs.getString("attendance"),
                rs.getTimestamp("register_at")?.toInstant()
            )
        },
        REHEARSAL_ID
    ).associateBy { it.personId }

    private fun count(table: String): Long =
        jdbc.queryForObject("SELECT count(*) FROM $table", Long::class.java)!!

    private data class Row(val personId: Long, val response: String, val attendance: String, val registerAt: Instant?)

    private companion object {
        const val GROUP_ID = 960001L
        const val OTHER_GROUP_ID = 960002L

        const val ACTOR_PERSON = 960001L
        const val MEMBER_A = 960002L
        const val MEMBER_B = 960003L
        const val MEMBER_C = 960004L
        const val MEMBER_OUTSIDE = 960005L
        const val UNKNOWN_PERSON = 960099L

        const val ADMIN_USER = 960009L
        const val MUSICIAN_USER = 960010L
        const val NO_PERSON_USER = 960011L
        const val OUTSIDER_USER = 960012L

        const val REHEARSAL_ID = 960001L
        const val UNKNOWN_REHEARSAL = 969999L

        val CONVOKED_PERSONS = setOf(ACTOR_PERSON, MEMBER_A, MEMBER_B, MEMBER_C)
        val REGISTERED_AT: Instant = Instant.parse("2026-05-06T07:08:09Z")
    }
}
