package com.treintaytres.rehearsal.services

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.rehearsal.dtos.requests.AttendanceMarkRequestDto
import com.treintaytres.rehearsal.models.Attendance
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
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.Instant

/**
 * Attendance is recorded, not overwritten.
 *
 * The old implementation keyed every submitted row by `currentUser().id`, so marking three
 * members rewrote the actor's row three times and left the members untouched. This test
 * marks three members and asserts that exactly those three rows change, that the actor's
 * row keeps its state, and that no registration timestamp is rewritten.
 */
@SpringBootTest
@Transactional
class TakeAttendanceWriteTest {

    @Autowired
    private lateinit var personRehearsalService: PersonRehearsalService

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    @BeforeEach
    fun seed() {
        jdbc.update(
            "INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)",
            GROUP_ID, "Attendance Section"
        )
        listOf(
            ACTOR_PERSON to "Actor Leader",
            MEMBER_A to "Member A",
            MEMBER_B to "Member B",
            MEMBER_C to "Member C",
            STRANGER to "Not Convoked"
        ).forEach { (personId, fullName) ->
            jdbc.update(
                "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
                personId, fullName, "600000000", GROUP_ID
            )
        }
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'ADMIN', true, ?)",
            ACTOR_USER, "actor@example.test", ACTOR_PERSON
        )
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, 'Sectional', '', now(), point(0,0), ?, 'SCHEDULED', '01:00:00')",
            REHEARSAL_ID, ACTOR_USER
        )
        listOf(ACTOR_PERSON, MEMBER_A, MEMBER_B, MEMBER_C).forEach { personId ->
            jdbc.update(
                "INSERT INTO person_ensayo (person_id, ensayo_id, response, attendance, register_at) "
                    + "VALUES (?, ?, 'INVITED', 'PENDING', ?)",
                personId, REHEARSAL_ID, Timestamp.from(REGISTERED_AT)
            )
        }
        authenticateAsAdmin()
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `marking three members changes exactly those three rows`() {
        personRehearsalService.takeAttendance(
            REHEARSAL_ID,
            listOf(
                AttendanceMarkRequestDto(MEMBER_A, Attendance.ATTENDED),
                AttendanceMarkRequestDto(MEMBER_B, Attendance.MISSES),
                AttendanceMarkRequestDto(MEMBER_C, Attendance.ATTENDED)
            )
        )
        entityManager.flush()

        val rows = rows()
        assertEquals(
            setOf(ACTOR_PERSON, MEMBER_A, MEMBER_B, MEMBER_C),
            rows.keys,
            "attendance taking must not add or remove rows"
        )
        assertEquals(Attendance.PENDING.name, rows.getValue(ACTOR_PERSON).attendance, "the actor's row must be untouched")
        assertEquals(Attendance.ATTENDED.name, rows.getValue(MEMBER_A).attendance)
        assertEquals(Attendance.MISSES.name, rows.getValue(MEMBER_B).attendance)
        assertEquals(Attendance.ATTENDED.name, rows.getValue(MEMBER_C).attendance)
        assertEquals(
            setOf(MEMBER_A, MEMBER_B, MEMBER_C),
            rows.values.filter { it.attendance != Attendance.PENDING.name }.map { it.personId }.toSet(),
            "exactly the three submitted members must change"
        )
        rows.values.forEach { row ->
            assertEquals(REGISTERED_AT, row.registerAt, "marking attendance must not rewrite register_at")
            assertEquals("INVITED", row.response, "a mark never writes the member's answer")
        }
    }

    @Test
    fun `marking a member who is not convoked changes nothing`() {
        val before = rows()

        val thrown = assertThrows(InvalidRequestException::class.java) {
            personRehearsalService.takeAttendance(
                REHEARSAL_ID,
                listOf(
                    AttendanceMarkRequestDto(MEMBER_A, Attendance.ATTENDED),
                    AttendanceMarkRequestDto(STRANGER, Attendance.MISSES)
                )
            )
        }
        entityManager.flush()

        assertEquals("Person $STRANGER is not convoked to rehearsal $REHEARSAL_ID", thrown.message)
        assertEquals(before, rows(), "a rejected batch must leave every row as it was")
        assertEquals(
            setOf(ACTOR_PERSON, MEMBER_A, MEMBER_B, MEMBER_C),
            rows().keys,
            "a rejected batch must not create the row of the person it rejected"
        )
    }

    private fun rows(): Map<Long, Row> = jdbc.query(
        "SELECT person_id, response::text, attendance::text, register_at FROM person_ensayo WHERE ensayo_id = ? ORDER BY person_id",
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

    private fun authenticateAsAdmin() {
        val actor = User().apply {
            id = ACTOR_USER
            email = "actor@example.test"
            role = Role.ADMIN
        }
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            actor,
            null,
            listOf(SimpleGrantedAuthority("ROLE_${Role.ADMIN.name}"))
        )
    }

    private data class Row(val personId: Long, val response: String, val attendance: String, val registerAt: Instant?)

    private companion object {
        const val GROUP_ID = 930001L
        const val ACTOR_USER = 930009L
        const val REHEARSAL_ID = 930001L
        const val ACTOR_PERSON = 930001L
        const val MEMBER_A = 930002L
        const val MEMBER_B = 930003L
        const val MEMBER_C = 930004L
        const val STRANGER = 930005L
        val REGISTERED_AT: Instant = Instant.parse("2026-03-04T05:06:07Z")
    }
}
