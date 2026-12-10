package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.AttendanceMarkRequestDto
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.models.MemberResponse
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
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.Instant

/**
 * The musician's answer and the leader's mark are two independent facts (S8).
 *
 * The row used to hold one column with five values, so writing a mark destroyed the answer and
 * answering destroyed the mark. Each of the two writers now owns exactly one column, and these
 * tests write each one against a row that already carries the other, which is the case that
 * used to refuse the request:
 *
 * - marking `ATTENDED` on a `CONFIRMED` row leaves `response = CONFIRMED`;
 * - answering `DENIED` on an `ATTENDED` row leaves `attendance = ATTENDED`;
 * - clearing a mark back to `PENDING` works and touches nothing else.
 *
 * The assertions read the stored row through the database, so a write that touched the other
 * column would fail even if the service answered successfully.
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
        // The leader is an administrator with no person of their own: `person_id` is unique, and
        // an admin needs none to mark a batch.
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'ADMIN', true, NULL)",
            LEADER_USER, "leader@response.test"
        )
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
            REHEARSAL_ID, LEADER_USER
        )
        jdbc.update("INSERT INTO ensayo_group (ensayo_id, group_id) VALUES (?, ?)", REHEARSAL_ID, GROUP_ID)

        // The member answered and nobody has marked them yet; the colleague was marked without
        // answering. Every case below writes on top of one of these two pairs.
        row(MEMBER_PERSON, MemberResponse.CONFIRMED, Attendance.PENDING)
        row(COLLEAGUE_PERSON, MemberResponse.INVITED, Attendance.ATTENDED)
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `marking attended on a confirmed row leaves the answer untouched`() {
        authenticateAsLeader()

        personRehearsalService.takeAttendance(
            REHEARSAL_ID,
            listOf(AttendanceMarkRequestDto(MEMBER_PERSON, Attendance.ATTENDED))
        )
        entityManager.flush()

        assertEquals(MemberResponse.CONFIRMED, rows().getValue(MEMBER_PERSON).response, "the mark must not erase the answer")
        assertEquals(Attendance.ATTENDED, rows().getValue(MEMBER_PERSON).attendance)
        assertEquals(
            Row(COLLEAGUE_PERSON, MemberResponse.INVITED, Attendance.ATTENDED),
            rows().getValue(COLLEAGUE_PERSON),
            "marking one member must not touch another"
        )
    }

    @Test
    fun `answering denied on an attended row leaves the mark untouched`() {
        authenticateAsMember()

        personRehearsalService.respond(REHEARSAL_ID, MemberResponse.DENIED)
        entityManager.flush()

        assertEquals(MemberResponse.DENIED, rows().getValue(MEMBER_PERSON).response)
        assertEquals(
            Attendance.PENDING,
            rows().getValue(MEMBER_PERSON).attendance,
            "an answer must not erase the mark"
        )
        assertEquals(
            Row(COLLEAGUE_PERSON, MemberResponse.INVITED, Attendance.ATTENDED),
            rows().getValue(COLLEAGUE_PERSON),
            "answering must never touch another member's row"
        )
    }

    @Test
    fun `a member may withdraw their answer back to invited`() {
        authenticateAsMember()

        personRehearsalService.respond(REHEARSAL_ID, MemberResponse.DENIED)
        personRehearsalService.respond(REHEARSAL_ID, MemberResponse.INVITED)
        entityManager.flush()

        assertEquals(
            MemberResponse.INVITED,
            rows().getValue(MEMBER_PERSON).response,
            "all three answers are accepted, so an answer can be withdrawn"
        )
        assertEquals(Attendance.PENDING, rows().getValue(MEMBER_PERSON).attendance)
    }

    @Test
    fun `clearing a mark back to pending works`() {
        authenticateAsLeader()

        personRehearsalService.takeAttendance(
            REHEARSAL_ID,
            listOf(AttendanceMarkRequestDto(COLLEAGUE_PERSON, Attendance.PENDING))
        )
        entityManager.flush()

        assertEquals(
            Attendance.PENDING,
            rows().getValue(COLLEAGUE_PERSON).attendance,
            "PENDING is accepted so the leader can clear a mark"
        )
        assertEquals(
            MemberResponse.INVITED,
            rows().getValue(COLLEAGUE_PERSON).response,
            "clearing a mark says nothing about the answer"
        )
    }

    @Test
    fun `a musician cannot write another person's row`() {
        val before = rows()
        authenticateAsMember()

        assertThrows(AccessDeniedException::class.java) {
            personRehearsalService.takeAttendance(
                REHEARSAL_ID,
                listOf(AttendanceMarkRequestDto(COLLEAGUE_PERSON, Attendance.MISSES))
            )
        }
        entityManager.flush()
        assertEquals(before, rows(), "a refused batch writes nothing")

        personRehearsalService.respond(REHEARSAL_ID, MemberResponse.DENIED)
        entityManager.flush()

        assertEquals(
            Row(COLLEAGUE_PERSON, MemberResponse.INVITED, Attendance.ATTENDED),
            rows().getValue(COLLEAGUE_PERSON),
            "the only row an answer can write is the caller's own"
        )
        assertEquals(MemberResponse.DENIED, rows().getValue(MEMBER_PERSON).response)
    }

    private fun row(personId: Long, response: MemberResponse, attendance: Attendance) =
        jdbc.update(
            "INSERT INTO person_ensayo (person_id, ensayo_id, response, attendance, register_at) " +
                "VALUES (?, ?, CAST(? AS member_response), CAST(? AS attendance_mark), ?)",
            personId, REHEARSAL_ID, response.name, attendance.name, Timestamp.from(REGISTERED_AT)
        )

    private fun rows(): Map<Long, Row> = jdbc.query(
        "SELECT person_id, response::text, attendance::text, register_at FROM person_ensayo " +
            "WHERE ensayo_id = ? ORDER BY person_id",
        { rs, _ ->
            Row(
                rs.getLong("person_id"),
                MemberResponse.valueOf(rs.getString("response")),
                Attendance.valueOf(rs.getString("attendance"))
            )
        },
        REHEARSAL_ID
    ).associateBy { it.personId }

    private fun authenticateAsMember() = signIn(MEMBER_USER, "member@response.test", MEMBER_PERSON, Role.MUSICIAN)

    private fun authenticateAsLeader() = signIn(LEADER_USER, "leader@response.test", MEMBER_PERSON, Role.ADMIN)

    private fun signIn(userId: Long, email: String, personId: Long, role: Role) {
        val user = User().apply {
            id = userId
            this.email = email
            this.role = role
            this.person = Person().apply { id = personId }
        }
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            user,
            null,
            listOf(SimpleGrantedAuthority("ROLE_${role.name}"))
        )
    }

    private data class Row(val personId: Long, val response: MemberResponse, val attendance: Attendance)

    private companion object {
        const val GROUP_ID = 940001L
        const val LEADER_USER = 940008L
        const val MEMBER_USER = 940009L
        const val COLLEAGUE_USER = 940010L
        const val REHEARSAL_ID = 940001L
        const val MEMBER_PERSON = 940001L
        const val COLLEAGUE_PERSON = 940002L
        val REGISTERED_AT: Instant = Instant.parse("2026-03-04T05:06:07Z")
    }
}
