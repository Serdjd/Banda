package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.models.Rehearsal
import com.treintaytres.shared.service.MailService
import com.treintaytres.user.models.User
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityNotFoundException
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.postgresql.geometric.PGpoint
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
 * Deleting a rehearsal removes the attendance rows it owns, whatever context made it.
 *
 * `Rehearsal.attendances` cascades the removal, but that collection is not how the rows are
 * written: creation inserts them through the repository, so in the persistence context that
 * created the rehearsal the collection is an initialized empty set while the rows are already
 * in the database. A delete that trusts it either leaves the rows behind or, worse, trips
 * Hibernate's transient-reference check at flush — which is exactly what used to happen.
 *
 * The same delete must work in every ordering a real caller can produce: created and deleted
 * inside one context, created there and deleted after an intermediate flush, loaded fresh,
 * and created by a previous context. A rehearsal with no attendance at all, and one that
 * carries attendance but no convocation, must go the same way.
 */
@SpringBootTest
@Transactional
@Import(RehearsalDeletionTest.SilentMailConfig::class)
class RehearsalDeletionTest {

    @Autowired
    private lateinit var rehearsalService: RehearsalService

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_A, "Deletion Section A")
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_EMPTY, "Deletion Section Empty")

        listOf(
            MEMBER_A1 to "Deletion Member A1",
            MEMBER_A2 to "Deletion Member A2"
        ).forEach { (personId, fullName) ->
            jdbc.update(
                "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
                personId, fullName, "600000000", GROUP_A
            )
        }

        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'ADMIN', true, ?)",
            ADMIN_USER, "deletion-admin@deletion.test", MEMBER_A1
        )

        // A rehearsal nobody deletes: its own attendance row must survive every deletion below.
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, 'Untouched Rehearsal', '', ?, point(1,2), ?, 'SCHEDULED', '01:00:00')",
            UNRELATED_REHEARSAL, Timestamp.from(UNRELATED_DATE), ADMIN_USER
        )
        jdbc.update(
            "INSERT INTO person_ensayo (person_id, ensayo_id, attendance, register_at) VALUES (?, ?, 'ATTENDED', ?)",
            MEMBER_A1, UNRELATED_REHEARSAL, Timestamp.from(UNRELATED_DATE)
        )

        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            entityManager.getReference(User::class.java, ADMIN_USER),
            null,
            listOf(SimpleGrantedAuthority("ROLE_ADMIN"))
        )
    }

    @AfterEach
    fun clearState() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `deleting a rehearsal created and deleted in the same persistence context removes both`() {
        val created = rehearsalService.save(request(listOf(GROUP_A)))
        entityManager.flush()
        assertEquals(2, attendanceRows(created.id).size, "the fixture must have convoked the section's two members")

        rehearsalService.delete(created.id)
        entityManager.flush()

        assertRehearsalIsGone(created.id)
        assertEquals(emptySet<Long>(), attendanceRows(created.id), "the attendance rows this rehearsal owned must go with it")
        assertUnrelatedRehearsalSurvives()
    }

    @Test
    fun `deleting a rehearsal created and deleted without an intermediate flush removes both`() {
        val created = rehearsalService.save(request(listOf(GROUP_A)))

        rehearsalService.delete(created.id)
        entityManager.flush()

        assertRehearsalIsGone(created.id)
        assertEquals(emptySet<Long>(), attendanceRows(created.id))
        assertUnrelatedRehearsalSurvives()
    }

    @Test
    fun `deleting a rehearsal loaded in a later persistence context removes both`() {
        val created = rehearsalService.save(request(listOf(GROUP_A)))
        entityManager.flush()

        // The request that deletes arrives on its own, in a context that never created it.
        entityManager.clear()
        rehearsalService.delete(created.id)
        entityManager.flush()

        assertRehearsalIsGone(created.id)
        assertEquals(emptySet<Long>(), attendanceRows(created.id))
        assertUnrelatedRehearsalSurvives()
    }

    @Test
    fun `deleting a rehearsal whose attendance collection was already loaded removes both`() {
        val created = rehearsalService.save(request(listOf(GROUP_A)))
        entityManager.flush()

        // Loaded fresh, the collection holds the rows; created here, the very same collection
        // is an initialized empty set. Both orderings must delete identically.
        entityManager.clear()
        val loaded = entityManager.find(Rehearsal::class.java, created.id)
        assertEquals(2, loaded.attendances.size, "the collection must be initialized before the delete")

        rehearsalService.delete(created.id)
        entityManager.flush()

        assertRehearsalIsGone(created.id)
        assertEquals(emptySet<Long>(), attendanceRows(created.id))
        assertUnrelatedRehearsalSurvives()
    }

    @Test
    fun `deleting a rehearsal that owns attendance but no convocation still removes both`() {
        jdbc.update(
            "INSERT INTO ensayo (id, title, comment, date, location, created_by, state, initial_duration) " +
                "VALUES (?, 'Seeded Rehearsal', '', ?, point(1,2), ?, 'SCHEDULED', '01:00:00')",
            SEEDED_REHEARSAL, Timestamp.from(SEEDED_DATE), ADMIN_USER
        )
        listOf(MEMBER_A1, MEMBER_A2).forEach { personId ->
            jdbc.update(
                "INSERT INTO person_ensayo (person_id, ensayo_id, attendance, register_at) VALUES (?, ?, 'ATTENDED', ?)",
                personId, SEEDED_REHEARSAL, Timestamp.from(SEEDED_DATE)
            )
        }

        rehearsalService.delete(SEEDED_REHEARSAL)
        entityManager.flush()

        assertRehearsalIsGone(SEEDED_REHEARSAL)
        assertEquals(emptySet<Long>(), attendanceRows(SEEDED_REHEARSAL))
        assertUnrelatedRehearsalSurvives()
    }

    @Test
    fun `deleting a rehearsal with no attendance at all still works`() {
        val created = rehearsalService.save(request(listOf(GROUP_EMPTY)))
        entityManager.flush()
        assertEquals(emptySet<Long>(), attendanceRows(created.id), "the empty section convokes nobody")

        rehearsalService.delete(created.id)
        entityManager.flush()

        assertRehearsalIsGone(created.id)
        assertUnrelatedRehearsalSurvives()
    }

    @Test
    fun `deleting a rehearsal that does not exist is still refused and removes nothing`() {
        val created = rehearsalService.save(request(listOf(GROUP_A)))
        entityManager.flush()

        val thrown = assertThrows(EntityNotFoundException::class.java) { rehearsalService.delete(UNKNOWN_REHEARSAL) }
        assertEquals(EntityNotFoundException::class.java, thrown.javaClass, "an unknown rehearsal answers its own 404")

        assertEquals(
            1L,
            jdbc.queryForObject("SELECT count(*) FROM ensayo WHERE id = ?", Long::class.java, created.id),
            "the rehearsal nobody named must still exist"
        )
        assertEquals(2, attendanceRows(created.id).size, "the rehearsal that was not named must keep its attendance")
        entityManager.flush()
        assertUnrelatedRehearsalSurvives()
    }

    private fun assertRehearsalIsGone(rehearsalId: Long) {
        assertEquals(
            0L,
            jdbc.queryForObject("SELECT count(*) FROM ensayo WHERE id = ?", Long::class.java, rehearsalId),
            "the rehearsal $rehearsalId must be gone"
        )
        assertEquals(
            0L,
            jdbc.queryForObject("SELECT count(*) FROM ensayo_group WHERE ensayo_id = ?", Long::class.java, rehearsalId),
            "the convocation rows must not survive the rehearsal"
        )
    }

    private fun assertUnrelatedRehearsalSurvives() {
        assertEquals(
            1L,
            jdbc.queryForObject("SELECT count(*) FROM ensayo WHERE id = ?", Long::class.java, UNRELATED_REHEARSAL),
            "a rehearsal nobody deleted must survive"
        )
        assertEquals(
            setOf(MEMBER_A1),
            attendanceRows(UNRELATED_REHEARSAL),
            "and so must the attendance it owns"
        )
        assertTrue(
            jdbc.queryForObject("SELECT count(*) FROM person WHERE id = ?", Long::class.java, MEMBER_A1) == 1L,
            "deleting a rehearsal must never remove the members it convoked"
        )
    }

    private fun attendanceRows(rehearsalId: Long): Set<Long> = jdbc
        .queryForList("SELECT person_id FROM person_ensayo WHERE ensayo_id = ?", Long::class.java, rehearsalId)
        .filterNotNull()
        .toSet()

    private fun request(groupIds: List<Long>) = RehearsalRequestDto(
        title = "Deletable Rehearsal",
        comment = "",
        date = NEW_DATE,
        duration = LocalTime.of(1, 0),
        location = PGpoint(0.0, 0.0),
        groupIds = groupIds
    )

    /**
     * The real sender would open an SMTP connection; creation notifies in a coroutine these
     * assertions never wait for, and deletion notifies nobody.
     */
    class SilentMailService : MailService {
        override suspend fun massiveSend(emails: List<String>, subject: String, text: String) = Unit
        override suspend fun send(email: String, subject: String, text: String) = Unit
        override suspend fun sendInvitation(invitationData: InvitationData) = Unit
    }

    @TestConfiguration
    class SilentMailConfig {
        @Bean
        @Primary
        fun silentMailService() = SilentMailService()
    }

    private companion object {
        const val GROUP_A = 970001L
        const val GROUP_EMPTY = 970002L

        const val MEMBER_A1 = 970001L
        const val MEMBER_A2 = 970002L
        const val ADMIN_USER = 970009L

        const val SEEDED_REHEARSAL = 970001L
        const val UNRELATED_REHEARSAL = 970002L
        const val UNKNOWN_REHEARSAL = 979999L

        val SEEDED_DATE: Instant = Instant.parse("2027-01-01T18:00:00Z")
        val UNRELATED_DATE: Instant = Instant.parse("2027-02-01T18:00:00Z")
        val NEW_DATE: Instant = Instant.parse("2027-06-01T18:00:00Z")
    }
}
