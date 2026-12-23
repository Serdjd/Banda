package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.responses.InvitationStatus
import com.treintaytres.auth.dtos.responses.InvitationSummaryResponse
import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.exceptions.TokenAlreadyUsedException
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.repositories.TokenRepository
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import jakarta.persistence.EntityManager
import jakarta.persistence.EntityNotFoundException
import java.sql.Timestamp
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.transaction.annotation.Transactional

/**
 * S1/S2: the sent invitations list derives each state and deleting one undoes it without
 * destroying the row, so a revoked token can neither be used nor stand in the way of a fresh
 * invitation for the same address.
 */
@SpringBootTest
@Transactional
class InvitationRevocationTest {

    @Autowired
    private lateinit var tokenService: TokenService

    @Autowired
    private lateinit var userRepository: UserRepository

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    @BeforeEach
    fun seed() {
        jdbc.update(
            "INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)",
            SECTION, "QA Revocation Section"
        )
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            ISSUER_PERSON, "QA Revocation Issuer", "695 000 111", SECTION
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST('ADMIN' AS role), true, ?)",
            ISSUER, ISSUER_EMAIL, ISSUER_PERSON
        )
    }

    @AfterEach
    fun clearSecurityContext() = SecurityContextHolder.clearContext()

    @Test
    fun `list derives pending accepted expired and revoked with newest first and id tie break`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val pendingCreated = now.minusSeconds(10)
        val acceptedOverOthersCreated = now.minusSeconds(15)
        val acceptedCreated = now.minusSeconds(20)
        val expiredCreated = now.minusSeconds(30)
        val revokedOverExpiredCreated = now.minusSeconds(35)
        val revokedCreated = now.minusSeconds(40)
        val tieCreated = now.minusSeconds(50)

        insertInvitation(
            id = PENDING_ID,
            token = PENDING_TOKEN,
            email = PENDING_EMAIL,
            groupId = SECTION,
            createdAt = pendingCreated,
            expiresAt = now.plusSeconds(86_400)
        )
        insertInvitation(
            id = ACCEPTED_OVER_OTHERS_ID,
            token = UUID.randomUUID(),
            email = "qa.revocation.accepted.priority@banda.test",
            groupId = SECTION,
            createdAt = acceptedOverOthersCreated,
            expiresAt = now.minusSeconds(3_600),
            usedAt = now.minusSeconds(5),
            revokedAt = now.minusSeconds(2)
        )
        insertInvitation(
            id = ACCEPTED_ID,
            token = ACCEPTED_TOKEN,
            email = "qa.revocation.accepted@banda.test",
            groupId = SECTION,
            createdAt = acceptedCreated,
            expiresAt = now.plusSeconds(86_400),
            usedAt = now.minusSeconds(1)
        )
        insertInvitation(
            id = EXPIRED_ID,
            token = EXPIRED_TOKEN,
            email = null,
            groupId = null,
            createdAt = expiredCreated,
            expiresAt = now.minusSeconds(3_600)
        )
        insertInvitation(
            id = REVOKED_OVER_EXPIRED_ID,
            token = UUID.randomUUID(),
            email = "qa.revocation.revoked.priority@banda.test",
            groupId = SECTION,
            createdAt = revokedOverExpiredCreated,
            expiresAt = now.minusSeconds(3_600),
            revokedAt = now.minusSeconds(4)
        )
        insertInvitation(
            id = REVOKED_ID,
            token = REVOKED_TOKEN,
            email = "qa.revocation.revoked@banda.test",
            groupId = SECTION,
            createdAt = revokedCreated,
            expiresAt = now.plusSeconds(86_400),
            revokedAt = now.minusSeconds(5)
        )
        insertInvitation(
            id = TIE_NEWER_ID,
            token = UUID.randomUUID(),
            email = "qa.revocation.tie.newer@banda.test",
            groupId = SECTION,
            createdAt = tieCreated,
            expiresAt = now.plusSeconds(86_400)
        )
        insertInvitation(
            id = TIE_OLDER_ID,
            token = UUID.randomUUID(),
            email = "qa.revocation.tie.older@banda.test",
            groupId = SECTION,
            createdAt = tieCreated,
            expiresAt = now.plusSeconds(86_400)
        )
        entityManager.flush()

        val listed = tokenService.listInvitations()
        val ours = listed.filter { it.id in OUR_IDS }

        assertEquals(
            listOf(
                PENDING_ID,
                ACCEPTED_OVER_OTHERS_ID,
                ACCEPTED_ID,
                EXPIRED_ID,
                REVOKED_OVER_EXPIRED_ID,
                REVOKED_ID,
                TIE_NEWER_ID,
                TIE_OLDER_ID
            ),
            ours.map { it.id },
            "newest first, id desc on equal created_at, accepted > revoked > expired > pending"
        )
        assertTrue(
            listed.zipWithNext().all { (newer, older) ->
                newer.createdAt > older.createdAt ||
                    (newer.createdAt == older.createdAt && newer.id > older.id)
            },
            "the whole list answers newest first: ${listed.map { it.id to it.createdAt }}"
        )

        val pending = ours.single { it.id == PENDING_ID }
        assertEquals(
            InvitationSummaryResponse(
                id = PENDING_ID,
                token = PENDING_TOKEN,
                inviteeMail = PENDING_EMAIL,
                groupId = SECTION,
                groupName = "QA Revocation Section",
                createdBy = ISSUER_EMAIL,
                createdAt = pendingCreated,
                expiresAt = now.plusSeconds(86_400),
                acceptedAt = null,
                revokedAt = null,
                status = InvitationStatus.PENDING
            ),
            pending
        )

        val accepted = ours.single { it.id == ACCEPTED_ID }
        assertEquals(InvitationStatus.ACCEPTED, accepted.status)
        assertEquals(now.minusSeconds(1), accepted.acceptedAt)
        assertNull(accepted.revokedAt)

        assertEquals(InvitationStatus.ACCEPTED, ours.single { it.id == ACCEPTED_OVER_OTHERS_ID }.status)

        val expired = ours.single { it.id == EXPIRED_ID }
        assertEquals(InvitationStatus.EXPIRED, expired.status)
        assertNull(expired.inviteeMail, "a legacy invitation may carry no address")
        assertNull(expired.groupId, "an email-only invitation carries no section")
        assertNull(expired.groupName)
        assertNull(expired.acceptedAt)
        assertNull(expired.revokedAt)

        val revoked = ours.single { it.id == REVOKED_ID }
        assertEquals(InvitationStatus.REVOKED, revoked.status)
        assertEquals(now.minusSeconds(5), revoked.revokedAt)
        assertNull(revoked.acceptedAt)

        assertEquals(InvitationStatus.REVOKED, ours.single { it.id == REVOKED_OVER_EXPIRED_ID }.status)
        assertEquals(InvitationStatus.PENDING, ours.single { it.id == TIE_NEWER_ID }.status)
    }

    @Test
    fun `revoking a pending invitation marks it revoked and answers its summary`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val expiresAt = now.plusSeconds(86_400)
        insertInvitation(
            id = REVOKE_PENDING_ID,
            token = REVOKE_PENDING_TOKEN,
            email = "qa.revocation.pending@banda.test",
            groupId = SECTION,
            createdAt = now.minusSeconds(5),
            expiresAt = expiresAt
        )
        entityManager.flush()

        val revoked = tokenService.revokeInvitation(REVOKE_PENDING_ID)
        entityManager.flush()

        assertEquals(InvitationStatus.REVOKED, revoked.status)
        assertEquals(REVOKE_PENDING_ID, revoked.id)
        assertEquals(REVOKE_PENDING_TOKEN, revoked.token)
        assertEquals("qa.revocation.pending@banda.test", revoked.inviteeMail)
        assertEquals(SECTION, revoked.groupId)
        assertEquals("QA Revocation Section", revoked.groupName)
        assertEquals(ISSUER_EMAIL, revoked.createdBy)
        assertEquals(expiresAt, revoked.expiresAt)
        assertNotNull(revoked.revokedAt, "the summary carries the revocation instant")
        assertNull(revoked.acceptedAt)

        val row = jdbc.queryForMap(
            "SELECT used_at, revoked_at FROM token WHERE id = ?",
            REVOKE_PENDING_ID
        )
        assertNull(row["used_at"], "revoking never consumes the invitation")
        assertEquals(
            revoked.revokedAt,
            (row["revoked_at"] as Timestamp).toInstant(),
            "the stored revocation is the one answered"
        )
    }

    @Test
    fun `revoking an expired unused invitation works`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        insertInvitation(
            id = REVOKE_EXPIRED_ID,
            token = UUID.randomUUID(),
            email = "qa.revocation.expired@banda.test",
            groupId = SECTION,
            createdAt = now.minusSeconds(86_500),
            expiresAt = now.minusSeconds(100)
        )
        entityManager.flush()

        val revoked = tokenService.revokeInvitation(REVOKE_EXPIRED_ID)
        entityManager.flush()

        assertEquals(InvitationStatus.REVOKED, revoked.status)
        assertNotNull(revoked.revokedAt)
        assertNull(revoked.acceptedAt)
        assertNotNull(
            jdbc.queryForObject(
                "SELECT revoked_at FROM token WHERE id = ?",
                Timestamp::class.java,
                REVOKE_EXPIRED_ID
            ),
            "an expired-but-unused invitation may still be revoked"
        )
    }

    @Test
    fun `revoking an accepted invitation answers 400 with a clear detail and leaves the row untouched`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val usedAt = now.minusSeconds(20)
        insertInvitation(
            id = REVOKE_ACCEPTED_ID,
            token = UUID.randomUUID(),
            email = "qa.revocation.accepted.revoke@banda.test",
            groupId = SECTION,
            createdAt = now.minusSeconds(40),
            expiresAt = now.plusSeconds(86_400),
            usedAt = usedAt
        )
        entityManager.flush()

        val refused = assertThrows(InvalidRequestException::class.java) {
            tokenService.revokeInvitation(REVOKE_ACCEPTED_ID)
        }

        assertEquals(
            "Invitation $REVOKE_ACCEPTED_ID was already accepted and cannot be revoked",
            refused.message
        )
        entityManager.flush()
        val row = jdbc.queryForMap(
            "SELECT used_at, revoked_at FROM token WHERE id = ?",
            REVOKE_ACCEPTED_ID
        )
        assertEquals(usedAt, (row["used_at"] as Timestamp).toInstant(), "the acceptance stays recorded")
        assertNull(row["revoked_at"], "an accepted invitation is not revoked")
    }

    @Test
    fun `revoking an already revoked invitation answers 400 and keeps its revocation`() {
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        val originalRevokedAt = now.minusSeconds(30)
        insertInvitation(
            id = REVOKE_TWICE_ID,
            token = UUID.randomUUID(),
            email = "qa.revocation.twice@banda.test",
            groupId = SECTION,
            createdAt = now.minusSeconds(60),
            expiresAt = now.plusSeconds(86_400),
            revokedAt = originalRevokedAt
        )
        entityManager.flush()

        val refused = assertThrows(InvalidRequestException::class.java) {
            tokenService.revokeInvitation(REVOKE_TWICE_ID)
        }

        assertEquals("Invitation $REVOKE_TWICE_ID was already revoked", refused.message)
        entityManager.flush()
        val stored = jdbc.queryForObject(
            "SELECT revoked_at FROM token WHERE id = ?",
            Timestamp::class.java,
            REVOKE_TWICE_ID
        )
        assertEquals(
            originalRevokedAt,
            requireNotNull(stored).toInstant(),
            "a second revocation does not rewrite the instant"
        )
    }

    @Test
    fun `revoking an unknown invitation answers 404`() {
        val missing = 974_999L

        val refused = assertThrows(EntityNotFoundException::class.java) {
            tokenService.revokeInvitation(missing)
        }

        assertEquals("Invitation with id $missing not found", refused.message)
    }

    @Test
    fun `a revoked token is refused and the address can be invited again with a fresh usable token`() {
        val email = "qa.revocation.reinvite@banda.test"
        val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
        insertInvitation(
            id = REINVITE_ID,
            token = REINVITE_TOKEN,
            email = email,
            groupId = SECTION,
            createdAt = now.minusSeconds(10),
            expiresAt = now.plusSeconds(86_400)
        )
        entityManager.flush()

        val issuer = User().apply {
            id = ISSUER
            this.email = ISSUER_EMAIL
            role = Role.ADMIN
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(issuer, null, issuer.authorities)

        val revoked = tokenService.revokeInvitation(REINVITE_ID)
        entityManager.flush()
        assertEquals(InvitationStatus.REVOKED, revoked.status)

        assertThrows(InvalidTokenException::class.java) {
            tokenService.validateToken(REINVITE_TOKEN)
        }
        assertThrows(TokenAlreadyUsedException::class.java) {
            tokenService.consumeToken(REINVITE_ID, ISSUER)
        }
        assertEquals(
            0L,
            jdbc.queryForObject(
                "SELECT count(*) FROM token WHERE id = ? AND used_at IS NOT NULL",
                Long::class.java,
                REINVITE_ID
            ),
            "a revoked token cannot be consumed"
        )

        val fresh = tokenService.generateToken(SECTION, email)
        entityManager.flush()

        assertTrue(fresh.token != REINVITE_TOKEN, "the revoked token is not reused as pending")
        val newToken = tokenService.validateToken(fresh.token)
        assertEquals(fresh.token, newToken.token)
        assertEquals(email, newToken.inviteeEmail)
        assertEquals(
            2L,
            jdbc.queryForObject(
                "SELECT count(*) FROM token WHERE lower(invitee_email) = lower(?)",
                Long::class.java,
                email
            ),
            "the revoked row is kept and a fresh invitation is stored"
        )
        assertEquals(
            1L,
            jdbc.queryForObject(
                "SELECT count(*) FROM token WHERE lower(invitee_email) = lower(?) " +
                    "AND used_at IS NULL AND revoked_at IS NULL",
                Long::class.java,
                email
            ),
            "only the fresh invitation is live"
        )
    }

    private fun insertInvitation(
        id: Long,
        token: UUID,
        email: String?,
        groupId: Long?,
        createdAt: Instant,
        expiresAt: Instant,
        usedAt: Instant? = null,
        revokedAt: Instant? = null
    ) {
        jdbc.update(
            "INSERT INTO token (id, token, invitee_email, group_id, created_by, " +
                "created_at, expired_at, used_at, revoked_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            id,
            token,
            email,
            groupId,
            ISSUER,
            Timestamp.from(createdAt),
            Timestamp.from(expiresAt),
            usedAt?.let(Timestamp::from),
            revokedAt?.let(Timestamp::from)
        )
    }

    private companion object {
        const val SECTION = 974_101L
        const val ISSUER_PERSON = 974_201L
        const val ISSUER = 974_301L
        const val ISSUER_EMAIL = "qa.revocation.issuer@banda.test"

        const val PENDING_ID = 974_401L
        const val ACCEPTED_OVER_OTHERS_ID = 974_402L
        const val ACCEPTED_ID = 974_403L
        const val EXPIRED_ID = 974_404L
        const val REVOKED_OVER_EXPIRED_ID = 974_405L
        const val REVOKED_ID = 974_406L
        const val TIE_NEWER_ID = 974_408L
        const val TIE_OLDER_ID = 974_407L

        const val REVOKE_PENDING_ID = 974_411L
        const val REVOKE_EXPIRED_ID = 974_412L
        const val REVOKE_ACCEPTED_ID = 974_413L
        const val REVOKE_TWICE_ID = 974_414L
        const val REINVITE_ID = 974_415L

        val PENDING_TOKEN: UUID = UUID.fromString("0a4f3c5e-0001-4a11-8b10-000000000001")
        val ACCEPTED_TOKEN: UUID = UUID.fromString("0a4f3c5e-0001-4a11-8b10-000000000002")
        val EXPIRED_TOKEN: UUID = UUID.fromString("0a4f3c5e-0001-4a11-8b10-000000000003")
        val REVOKED_TOKEN: UUID = UUID.fromString("0a4f3c5e-0001-4a11-8b10-000000000004")
        val REVOKE_PENDING_TOKEN: UUID = UUID.fromString("0a4f3c5e-0001-4a11-8b10-000000000011")
        val REINVITE_TOKEN: UUID = UUID.fromString("0a4f3c5e-0001-4a11-8b10-000000000015")
        const val PENDING_EMAIL = "qa.revocation.pending.list@banda.test"

        val OUR_IDS = setOf(
            PENDING_ID,
            ACCEPTED_OVER_OTHERS_ID,
            ACCEPTED_ID,
            EXPIRED_ID,
            REVOKED_OVER_EXPIRED_ID,
            REVOKED_ID,
            TIE_NEWER_ID,
            TIE_OLDER_ID
        )
    }
}
