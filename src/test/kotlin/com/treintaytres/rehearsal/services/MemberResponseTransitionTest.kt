package com.treintaytres.rehearsal.services

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.Instant

/**
 * What a member may answer, and what they may no longer answer (S7).
 *
 * `ATTENDED` and `MISSES` are the organiser's record of what happened. Once one is stored it
 * is a fact about the past, so a member's later `CONFIRMED` or `DENIED` must not erase it:
 * the answer is refused and the row keeps its value. Answering over the member's own earlier
 * `CONFIRMED`/`DENIED` stays allowed, because that is the same question being answered again.
 *
 * The assertions read the stored row through the database, so a refusal that still wrote
 * something would fail even if the service answered with the right error.
 */
@SpringBootTest
@Transactional
class MemberResponseTransitionTest {

    @Autowired
    private lateinit var personRehearsalService: PersonRehearsalService

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_ID, "Response Section")
        listOf(MEMBER_PERSON to "Answering Member", COLLEAGUE_PERSON to "Marked Colleague").forEach { (personId, fullName) ->
            jdbc.update(
                "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
                personId, fullName, "600000000", GROUP_ID
            )
        }
        listOf(
            Triple(MEMBER_USER, "member@response.test", MEMBER_PERSON),
            Triple(COLLEAGUE_USER, "colleague@response.test", COLLEAGUE_PERSON)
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
            REHEARSAL_ID, MEMBER_USER
        )
        // The organiser has already recorded what happened.
        row(MEMBER_PERSON, Attendance.ATTENDED)
        row(COLLEAGUE_PERSON, Attendance.MISSES)
        authenticateAsMember()
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `a member cannot overwrite the attendance an organiser already recorded`() {
        val before = rows()

        listOf(Attendance.CONFIRMED, Attendance.DENIED).forEach { answer ->
            val thrown = assertThrows(InvalidRequestException::class.java) {
                personRehearsalService.respond(REHEARSAL_ID, answer)
            }

            assertEquals(
                "Attendance for person $MEMBER_PERSON in rehearsal $REHEARSAL_ID is already recorded as " +
                    "${Attendance.ATTENDED.name}, and a member's answer cannot overwrite the organiser's record",
                thrown.message
            )
        }

        entityManager.flush()
        assertEquals(before, rows(), "a refused answer must leave every stored attendance as it was")
        assertEquals(Attendance.ATTENDED.name, rows().getValue(MEMBER_PERSON).attendance)
    }

    @Test
    fun `a member cannot overwrite a recorded miss either`() {
        authenticateAsColleague()

        val thrown = assertThrows(InvalidRequestException::class.java) {
            personRehearsalService.respond(REHEARSAL_ID, Attendance.CONFIRMED)
        }

        assertEquals(
            "Attendance for person $COLLEAGUE_PERSON in rehearsal $REHEARSAL_ID is already recorded as " +
                "${Attendance.MISSES.name}, and a member's answer cannot overwrite the organiser's record",
            thrown.message
        )
        entityManager.flush()
        assertEquals(Attendance.MISSES.name, rows().getValue(COLLEAGUE_PERSON).attendance)
    }

    @Test
    fun `a member may still answer over their own earlier answer`() {
        record(MEMBER_PERSON, Attendance.INVITED)

        personRehearsalService.respond(REHEARSAL_ID, Attendance.CONFIRMED)
        entityManager.flush()
        assertEquals(Attendance.CONFIRMED.name, rows().getValue(MEMBER_PERSON).attendance)

        personRehearsalService.respond(REHEARSAL_ID, Attendance.DENIED)
        entityManager.flush()
        assertEquals(
            Attendance.DENIED.name,
            rows().getValue(MEMBER_PERSON).attendance,
            "DENIED still overwrites the member's own CONFIRMED"
        )
        assertEquals(
            Attendance.MISSES.name,
            rows().getValue(COLLEAGUE_PERSON).attendance,
            "answering must never touch another member's row"
        )
    }

    private fun row(personId: Long, attendance: Attendance) =
        jdbc.update(
            "INSERT INTO person_ensayo (person_id, ensayo_id, attendance, register_at) VALUES (?, ?, CAST(? AS attendance), ?)",
            personId, REHEARSAL_ID, attendance.name, Timestamp.from(REGISTERED_AT)
        )

    private fun record(personId: Long, attendance: Attendance) {
        jdbc.update(
            "UPDATE person_ensayo SET attendance = CAST(? AS attendance) WHERE person_id = ? AND ensayo_id = ?",
            attendance.name, personId, REHEARSAL_ID
        )
        entityManager.clear()
    }

    private fun rows(): Map<Long, Row> = jdbc.query(
        "SELECT person_id, attendance::text, register_at FROM person_ensayo WHERE ensayo_id = ? ORDER BY person_id",
        { rs, _ -> Row(rs.getLong("person_id"), rs.getString("attendance"), rs.getTimestamp("register_at")?.toInstant()) },
        REHEARSAL_ID
    ).associateBy { it.personId }

    private fun authenticateAsMember() = signIn(MEMBER_USER, "member@response.test", MEMBER_PERSON)

    private fun authenticateAsColleague() = signIn(COLLEAGUE_USER, "colleague@response.test", COLLEAGUE_PERSON)

    private fun signIn(userId: Long, email: String, personId: Long) {
        val user = User().apply {
            id = userId
            this.email = email
            role = Role.MUSICIAN
            this.person = Person().apply { id = personId }
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, emptyList())
    }

    private data class Row(val personId: Long, val attendance: String, val registerAt: Instant?)

    private companion object {
        const val GROUP_ID = 940001L
        const val MEMBER_USER = 940009L
        const val COLLEAGUE_USER = 940010L
        const val REHEARSAL_ID = 940001L
        const val MEMBER_PERSON = 940001L
        const val COLLEAGUE_PERSON = 940002L
        val REGISTERED_AT: Instant = Instant.parse("2026-03-04T05:06:07Z")
    }
}
