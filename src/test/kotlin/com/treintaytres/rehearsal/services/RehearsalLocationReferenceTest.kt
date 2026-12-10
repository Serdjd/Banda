package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.shared.service.MailService
import com.treintaytres.user.models.User
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityNotFoundException
import java.time.Instant
import java.time.LocalTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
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
 * A rehearsal references a venue from the rehearsal catalog (S2).
 *
 * The venue replaced a bare `PGpoint`: a point cannot be rendered as the button the client
 * builds, because it has no name. `locationId: null` stays valid — the rehearsals that predate
 * the catalog keep their legacy coordinates and no venue, and nothing is fabricated for them.
 */
@SpringBootTest
@Transactional
@Import(RehearsalLocationReferenceTest.SilentMailConfig::class)
class RehearsalLocationReferenceTest {

    @Autowired
    private lateinit var rehearsalService: RehearsalService

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_ID, "Venue Section")
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            MEMBER_ID, "Venue Member", "600000000", GROUP_ID
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), 'ADMIN', true, ?)",
            ADMIN_USER, "venue-admin@venue.test", MEMBER_ID
        )
        jdbc.update(
            "INSERT INTO rehearsal_location (id, name, point, active) VALUES (?, ?, point(3,4), true)",
            VENUE_ID, "Sala con punto"
        )
        jdbc.update(
            "INSERT INTO rehearsal_location (id, name, point, active) VALUES (?, ?, null, true)",
            PLAIN_VENUE_ID, "Sala sin punto"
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
    fun `creating a rehearsal with a venue answers the nested venue`() {
        val response = rehearsalService.save(request(locationId = VENUE_ID))
        entityManager.flush()

        assertNotNull(response.location)
        assertEquals(VENUE_ID, response.location?.id)
        assertEquals("Sala con punto", response.location?.name)
        assertEquals(3.0, response.location?.point?.x)
        assertEquals(4.0, response.location?.point?.y)
        assertEquals(
            VENUE_ID,
            jdbc.queryForObject("SELECT location_id FROM ensayo WHERE id = ?", Long::class.java, response.id),
            "the reference is stored on the rehearsal"
        )
    }

    @Test
    fun `a venue without a point answers no point`() {
        val response = rehearsalService.save(request(locationId = PLAIN_VENUE_ID))
        entityManager.flush()

        assertEquals(PLAIN_VENUE_ID, response.location?.id)
        assertEquals("Sala sin punto", response.location?.name)
        assertNull(response.location?.point, "a venue known only by name has no coordinates")
    }

    @Test
    fun `an unknown venue is rejected with the id and creates no rehearsal`() {
        val rehearsalsBefore = count("ensayo")
        val attendancesBefore = count("person_ensayo")
        val convocationsBefore = count("ensayo_group")

        val thrown = assertThrows(EntityNotFoundException::class.java) {
            rehearsalService.save(request(locationId = UNKNOWN_VENUE_ID))
        }

        assertEquals("Rehearsal location with id $UNKNOWN_VENUE_ID not found", thrown.message)
        assertEquals(rehearsalsBefore, count("ensayo"), "a rejected creation stores no rehearsal")
        assertEquals(attendancesBefore, count("person_ensayo"), "a rejected creation stores no attendance")
        assertEquals(convocationsBefore, count("ensayo_group"), "a rejected creation stores no convocation")
    }

    @Test
    fun `a rehearsal without a venue round-trips with a null location`() {
        val created = rehearsalService.save(request(locationId = null))
        entityManager.flush()

        assertNull(created.location, "no venue is a real state, not a missing field")
        assertNull(
            jdbc.queryForObject("SELECT location_id FROM ensayo WHERE id = ?", Long::class.java, created.id),
            "and nothing is stored for it"
        )
        assertNull(
            jdbc.queryForObject("SELECT location::text FROM ensayo WHERE id = ?", String::class.java, created.id),
            "the legacy point column is nullable now, so a new rehearsal stores no point at all"
        )

        val detail = rehearsalService.detail(created.id)
        assertNull(detail.location, "reading it back answers the same null venue")
    }

    private fun request(locationId: Long?) = RehearsalRequestDto(
        title = "Sectional",
        comment = "",
        date = DATE,
        duration = LocalTime.of(1, 30),
        locationId = locationId,
        groupIds = listOf(GROUP_ID)
    )

    private fun count(table: String): Long =
        jdbc.queryForObject("SELECT count(*) FROM $table", Long::class.java)!!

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
        const val GROUP_ID = 991_001L
        const val MEMBER_ID = 991_001L
        const val ADMIN_USER = 991_009L
        const val VENUE_ID = 991_001L
        const val PLAIN_VENUE_ID = 991_002L
        const val UNKNOWN_VENUE_ID = 991_999L

        val DATE: Instant = Instant.parse("2027-06-01T18:00:00Z")
    }
}
