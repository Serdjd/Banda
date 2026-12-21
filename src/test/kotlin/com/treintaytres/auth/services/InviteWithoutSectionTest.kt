package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.responses.InvitationResponse
import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.user.repositories.UserRepository
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.transaction.annotation.Transactional

/**
 * S1: the invitation asks only for the email.
 *
 * The owner's request, verbatim: «no tiene ningún sentido q para invitar a alguien te pida el
 * grupo al que pertenece. Porque puede ser ya una persona creada con grupo asignado previamente.»
 * An invitation issued without a section is stored with a null group, is still a valid invitation
 * for its address, and re-issuing it answers the pending invitation the address already has.
 */
@SpringBootTest
@Transactional
class InviteWithoutSectionTest {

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
            SECTION, "QA Invite Email Only"
        )
        jdbc.update(
            "INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)",
            OTHER_SECTION, "QA Invite Email Only Other"
        )
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            ISSUER_PERSON, "QA Invite Email Only Issuer", "693 000 111", SECTION
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST('ADMIN' AS role), true, ?)",
            ISSUER, ISSUER_EMAIL, ISSUER_PERSON
        )
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            ACCOUNT_PERSON, "QA Invite Email Only Account", "693 000 222", SECTION
        )
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            requireNotNull(userRepository.findById(ISSUER).orElse(null)),
            null,
            emptyList()
        )
    }

    @AfterEach
    fun clear() = SecurityContextHolder.clearContext()

    @Test
    fun `an invitation without a section is stored with no group and validates`() {
        val email = "QA.Invite.NoSection@Test"
        val answer = tokenService.generateToken(null, "  $email  ")
        entityManager.flush()

        assertNull(answer.groupId, "an invitation that names no section answers no section")
        assertEquals("QA.Invite.NoSection@Test", answer.inviteeMail, "the address is trimmed")
        assertNull(storedGroupId(answer.token), "the stored row holds no group")
        assertEquals(1L, liveInvitations("QA.Invite.NoSection@Test"), "the invitation is stored once")

        val validated = tokenService.validateToken(answer.token)
        assertNull(validated.group, "an email-only invitation is a valid invitation")
        assertEquals("QA.Invite.NoSection@Test", validated.inviteeEmail)
    }

    @Test
    fun `re-issuing an invitation without a section answers the same pending token`() {
        val first: InvitationResponse = tokenService.generateToken(null, "qa.invite.same@banda.test")
        val second: InvitationResponse = tokenService.generateToken(null, "QA.Invite.Same@Banda.Test")

        assertEquals(first, second, "the second call answers the pending invitation, field by field")
        assertEquals(1L, liveInvitations("qa.invite.same@banda.test"), "one row per person, not one per call")
    }

    @Test
    fun `a pending invitation without a section is reused when the inviter later names one`() {
        val email = "qa.invite.reuse@banda.test"
        val first = tokenService.generateToken(null, email)

        val second = tokenService.generateToken(SECTION, email)

        assertEquals(first, second, "the address already has its pending invitation; nothing new is stored")
        assertEquals(1L, liveInvitations(email))
        assertNull(storedGroupId(first.token), "the pending invitation keeps the section it was issued with")
    }

    @Test
    fun `a pending invitation for a section is reused when the inviter names no section`() {
        val email = "qa.invite.reuse.section@banda.test"
        val first = tokenService.generateToken(SECTION, email)

        val second = tokenService.generateToken(null, email)

        assertEquals(first, second, "the request asks for no section, so the pending one is the invitation")
        assertEquals(SECTION, first.groupId, "the pending invitation keeps the section it was issued with")
        assertEquals(1L, liveInvitations(email))
    }

    @Test
    fun `an address that already has an account is still refused without a section`() {
        val email = "qa.invite.account@banda.test"
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST('MUSICIAN' AS role), true, ?)",
            ACCOUNT, email, ACCOUNT_PERSON
        )

        val refused = assertThrows(InvalidRequestException::class.java) {
            tokenService.generateToken(null, email)
        }

        assertEquals("An account with email $email already exists", refused.message)
        assertEquals(0L, liveInvitations(email), "a refused invitation stores nothing")
    }

    private fun storedGroupId(token: java.util.UUID): Long? = jdbc.query(
        "SELECT group_id FROM token WHERE token = ?",
        { resultSet, _ -> resultSet.getLong("group_id").takeUnless { resultSet.wasNull() } },
        token
    ).singleOrNull()

    private fun liveInvitations(email: String): Long = jdbc.queryForObject(
        "SELECT count(*) FROM token WHERE lower(invitee_email) = lower(?) AND used_at IS NULL",
        Long::class.java,
        email
    )!!

    private companion object {
        const val SECTION = 980_401L
        const val OTHER_SECTION = 980_402L
        const val ISSUER_PERSON = 981_401L
        const val ACCOUNT_PERSON = 981_402L
        const val ISSUER = 982_401L
        const val ACCOUNT = 982_402L
        const val ISSUER_EMAIL = "qa.invite.email.only.issuer@banda.test"
    }
}
