package com.treintaytres.rehearsal.services

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.models.MemberResponse
import com.treintaytres.shared.service.MailService
import com.treintaytres.user.models.User
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityNotFoundException
import java.util.concurrent.CopyOnWriteArrayList
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.transaction.annotation.Transactional

/**
 * Creating a rehearsal convokes sections, not people (S6).
 *
 * The rehearsal records the `group` rows it was created over in `ensayo_group`, and every
 * person of those sections gets one `person_ensayo` row in `INVITED`. `person` has no
 * `active` column, so nothing else is filtered: the sections the caller named are the only
 * criterion, and a section that does not exist aborts the creation instead of silently
 * convoking fewer people.
 *
 * A rehearsal that was created before `ensayo_group` existed keeps an empty convocation:
 * the sections it was convoked over were never recorded, and reading them back out of the
 * invited people would report as history a decision nobody made.
 */
@SpringBootTest
@Transactional
@Import(RehearsalConvocationTest.RecordingMailConfig::class)
class RehearsalConvocationTest {

    @Autowired
    private lateinit var rehearsalService: RehearsalService

    @Autowired
    private lateinit var recordingMail: RecordingMailService

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    @BeforeEach
    fun seed() {
        recordingMail.reset()

        listOf(
            GROUP_A to "Convoked Section A",
            GROUP_B to "Convoked Section B",
            GROUP_NOT_CONVOKED to "Unconvoked Section"
        ).forEach { (groupId, name) ->
            jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", groupId, name)
        }

        listOf(
            Triple(MEMBER_A1, "Alpha One", GROUP_A),
            Triple(MEMBER_A2, "Alpha Two", GROUP_A),
            Triple(MEMBER_B1, "Beta One", GROUP_B),
            Triple(MEMBER_OTHER, "Gamma One", GROUP_NOT_CONVOKED),
            Triple(ACTOR_PERSON, "Actor Leader", GROUP_NOT_CONVOKED)
        ).forEach { (personId, fullName, groupId) ->
            jdbc.update(
                "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
                personId, fullName, "600000000", groupId
            )
        }

        // Only two of the five members can be notified: the rest has no login.
        listOf(
            Triple(USER_A1, MEMBER_A1_EMAIL, MEMBER_A1),
            Triple(USER_B1, MEMBER_B1_EMAIL, MEMBER_B1),
            Triple(ACTOR_USER, ACTOR_EMAIL, ACTOR_PERSON)
        ).forEach { (userId, email, personId) ->
            jdbc.update(
                "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                    "VALUES (?, ?, 'secret', now(), now(), 'MUSICIAN', true, ?)",
                userId, email, personId
            )
        }

        // A rehearsal with attendance but no convocation: exactly what V3 left behind.
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, 'Pre-convocation Rehearsal', '', ?, point(1,2), ?, 'SCHEDULED', '01:00:00')",
            PRE_EXISTING_REHEARSAL, Timestamp.from(PRE_EXISTING_DATE), ACTOR_USER
        )
        jdbc.update(
            "INSERT INTO person_ensayo (person_id, ensayo_id, attendance, register_at) VALUES (?, ?, 'ATTENDED', ?)",
            MEMBER_A1, PRE_EXISTING_REHEARSAL, Timestamp.from(REGISTERED_AT)
        )

        val actor = entityManager.getReference(User::class.java, ACTOR_USER)
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            actor,
            null,
            listOf(SimpleGrantedAuthority("ROLE_ADMIN"))
        )
    }

    @AfterEach
    fun clearState() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `creating a rehearsal convokes every person of the requested sections once`() {
        val response = rehearsalService.save(request(listOf(GROUP_A, GROUP_B)))
        entityManager.flush()

        val rows = personEnsayoRows(response.id)

        assertEquals(
            setOf(MEMBER_A1, MEMBER_A2, MEMBER_B1),
            rows.keys,
            "one row per distinct person of both sections, and nobody from a section that was not requested"
        )
        rows.values.forEach { row ->
            assertEquals(MemberResponse.INVITED.name, row.response, "a newly convoked member starts as INVITED")
            assertEquals(Attendance.PENDING.name, row.attendance, "and the leader has not marked them yet")
        }
        assertEquals(
            setOf(GROUP_A, GROUP_B),
            convokedGroupIds(response.id),
            "the rehearsal records exactly the sections it was created over"
        )
        assertEquals(
            setOf(MEMBER_A1, MEMBER_A2, MEMBER_B1),
            response.musicians.map { it.id }.toSet()
        )
        assertEquals(3, response.musicians.size, "the response lists a person once")
    }

    @Test
    fun `a section named twice convokes each of its persons once`() {
        val response = rehearsalService.save(request(listOf(GROUP_A, GROUP_A, GROUP_B)))
        entityManager.flush()

        val rows = personEnsayoRows(response.id)

        assertEquals(setOf(MEMBER_A1, MEMBER_A2, MEMBER_B1), rows.keys)
        assertEquals(3, rows.size, "a person is convoked once, however many sections they are reachable through")
        assertEquals(3, response.musicians.size)
        assertEquals(setOf(GROUP_A, GROUP_B), convokedGroupIds(response.id))
    }

    @Test
    fun `an unknown section is rejected with a clear error and creates nothing`() {
        val rehearsalsBefore = count("ensayo")
        val attendancesBefore = count("person_ensayo")
        val convocationsBefore = countConvokedGroups()

        val thrown = assertThrows(EntityNotFoundException::class.java) {
            rehearsalService.save(request(listOf(GROUP_A, UNKNOWN_GROUP)))
        }

        assertEquals("Group with id $UNKNOWN_GROUP not found", thrown.message)
        assertEquals(rehearsalsBefore, count("ensayo"), "no rehearsal may be created")
        assertEquals(attendancesBefore, count("person_ensayo"), "no attendance row may be created")
        assertEquals(convocationsBefore, countConvokedGroups(), "and no convocation may be recorded")
    }

    @Test
    fun `a rehearsal that coincides with an existing one is still rejected`() {
        val rehearsalsBefore = count("ensayo")
        val convocationsBefore = countConvokedGroups()

        // A taken slot is invalid input: `InvalidRequestException` is what the advice answers as a
        // 400 with this message as `detail`, so the client can tell it from a server fault.
        val thrown = assertThrows(InvalidRequestException::class.java) {
            rehearsalService.save(request(listOf(GROUP_A), date = PRE_EXISTING_DATE))
        }

        assertEquals("An existing rehearsal coincides with the new one.", thrown.message)
        assertEquals(rehearsalsBefore, count("ensayo"))
        assertEquals(convocationsBefore, countConvokedGroups(), "and no convocation may be recorded")
    }

    @Test
    fun `the notification fan-out skips convoked members without a login`() {
        val response = rehearsalService.save(request(listOf(GROUP_A, GROUP_B)))
        entityManager.flush()

        assertEquals(
            ACTOR_USER,
            jdbc.queryForObject("SELECT created_by FROM ensayo WHERE id = ?", Long::class.java, response.id),
            "the rehearsal is still attributed to the caller"
        )
        assertEquals(
            setOf(MEMBER_A1_EMAIL, MEMBER_B1_EMAIL),
            awaitNotified(),
            "only convoked members that have a login are notified"
        )
    }

    @Test
    fun `a rehearsal that predates the convocation table keeps an empty convocation`() {
        assertEquals(emptySet<Long>(), convokedGroupIds(PRE_EXISTING_REHEARSAL))
        assertEquals(
            mapOf(MEMBER_A1 to Attendance.ATTENDED.name),
            personEnsayoRows(PRE_EXISTING_REHEARSAL).mapValues { it.value.attendance }
        )

        rehearsalService.addPersons(PRE_EXISTING_REHEARSAL, setOf(MEMBER_B1))
        entityManager.flush()

        assertEquals(
            emptySet<Long>(),
            convokedGroupIds(PRE_EXISTING_REHEARSAL),
            "editing a rehearsal must not fabricate the convocation it never had"
        )
        val rows = personEnsayoRows(PRE_EXISTING_REHEARSAL)
        assertEquals(Attendance.ATTENDED.name, rows.getValue(MEMBER_A1).attendance, "existing attendance is untouched")
        assertEquals(MemberResponse.INVITED.name, rows.getValue(MEMBER_A1).response, "a legacy mark carries no answer")
        assertEquals(REGISTERED_AT, rows.getValue(MEMBER_A1).registerAt)
        assertEquals(Attendance.PENDING.name, rows.getValue(MEMBER_B1).attendance)
        assertEquals(MemberResponse.INVITED.name, rows.getValue(MEMBER_B1).response, "a row added by hand starts unanswered")
    }

    @Test
    fun `deleting a convoked rehearsal removes its convocation`() {
        val response = rehearsalService.save(request(listOf(GROUP_A, GROUP_B)))
        entityManager.flush()
        assertEquals(setOf(GROUP_A, GROUP_B), convokedGroupIds(response.id))

        // A delete arrives as its own request: it loads the rehearsal into a fresh persistence
        // context instead of deleting the instance that created the convocation.
        entityManager.clear()
        rehearsalService.delete(response.id)
        entityManager.flush()

        assertEquals(emptySet<Long>(), convokedGroupIds(response.id), "the join rows must not survive the rehearsal")
        assertEquals(0, personEnsayoRows(response.id).size)

        val remaining = jdbc.queryForList("SELECT id FROM ensayo", Long::class.java).filterNotNull()
        assertTrue(PRE_EXISTING_REHEARSAL in remaining, "the rehearsal that was not deleted must survive")
        assertTrue(response.id !in remaining, "the deleted rehearsal must be gone")
    }

    private fun request(groupIds: List<Long>, date: Instant = NEW_DATE) = RehearsalRequestDto(
        title = "Sectional",
        comment = "",
        date = date,
        duration = LocalTime.of(1, 0),
        locationId = null,
        groupIds = groupIds
    )

    private fun personEnsayoRows(rehearsalId: Long): Map<Long, Row> = jdbc.query(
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

    private fun convokedGroupIds(rehearsalId: Long): Set<Long> = jdbc
        .queryForList("SELECT group_id FROM ensayo_group WHERE ensayo_id = ?", Long::class.java, rehearsalId)
        .filterNotNull()
        .toSet()

    private fun count(table: String): Long =
        jdbc.queryForObject("SELECT count(*) FROM $table", Long::class.java)!!

    private fun countConvokedGroups(): Long =
        jdbc.queryForObject("SELECT count(*) FROM ensayo_group", Long::class.java)!!

    /**
     * The fan-out is launched in a coroutine, so the assertion waits for it, bounded.
     */
    private fun awaitNotified(): Set<String> = runBlocking {
        withTimeout(10_000) {
            while (recordingMail.calls().isEmpty()) delay(10)
            recordingMail.calls().flatMap { it }.toSet()
        }
    }

    private data class Row(val personId: Long, val response: String, val attendance: String, val registerAt: Instant?)

    /**
     * The real sender would open an SMTP connection; the test only needs to see who was sent.
     */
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
        const val GROUP_A = 950001L
        const val GROUP_B = 950002L
        const val GROUP_NOT_CONVOKED = 950003L
        const val UNKNOWN_GROUP = 959999L

        const val MEMBER_A1 = 950001L
        const val MEMBER_A2 = 950002L
        const val MEMBER_B1 = 950003L
        const val MEMBER_OTHER = 950004L
        const val ACTOR_PERSON = 950005L

        const val USER_A1 = 950009L
        const val USER_B1 = 950010L
        const val ACTOR_USER = 950011L

        const val MEMBER_A1_EMAIL = "alpha-one@convocation.test"
        const val MEMBER_B1_EMAIL = "beta-one@convocation.test"
        const val ACTOR_EMAIL = "actor@convocation.test"

        const val PRE_EXISTING_REHEARSAL = 950001L

        val PRE_EXISTING_DATE: Instant = Instant.parse("2027-01-01T18:00:00Z")
        val NEW_DATE: Instant = Instant.parse("2027-06-01T18:00:00Z")
        val REGISTERED_AT: Instant = Instant.parse("2027-01-01T17:00:00Z")
    }
}
