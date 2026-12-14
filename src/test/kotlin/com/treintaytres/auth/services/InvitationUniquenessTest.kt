package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.responses.InvitationResponse
import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.user.repositories.UserRepository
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

/**
 * S7: one invitation per person.
 *
 * The owner's rule, verbatim: «que no te deje invitar a una persona que ya ha sido invitada o ya
 * tenga cuenta». These tests drive the service the endpoint uses, against the real database but
 * inside a rolled-back transaction, so the fixtures never outlive the run and the shared rows —
 * including the three live invitations one address already has — are only ever read.
 */
@SpringBootTest
@Transactional
class InvitationUniquenessTest {

    @Autowired
    private lateinit var tokenService: TokenService

    @Autowired
    private lateinit var userRepository: UserRepository

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @BeforeEach
    fun seed() {
        jdbc.update(
            "INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)",
            SECTION, "QA Q4 Link"
        )
        jdbc.update(
            "INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)",
            OTHER_SECTION, "QA Q4 Other"
        )
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            ISSUER_PERSON, "QA Q4 Invitation Issuer", "960 000 111", SECTION
        )
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            MEMBER_PERSON, "QA Q4 Account Holder", "960 000 222", SECTION
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST('ADMIN' AS role), true, ?)",
            ISSUER, ISSUER_EMAIL, ISSUER_PERSON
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
    fun `an address that already has an account is refused and stores no invitation`() {
        val email = "qa.q4.s7.account@banda.test"
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST('MUSICIAN' AS role), true, ?)",
            ACCOUNT, email, MEMBER_PERSON
        )

        val refused = assertThrows(InvalidRequestException::class.java) {
            tokenService.generateToken(SECTION, email)
        }

        assertEquals("An account with email $email already exists", refused.message)
        assertEquals(0L, liveInvitations(email), "a refused invitation stores nothing")
    }

    @Test
    fun `the same section twice answers the pending invitation instead of a second row`() {
        val first: InvitationResponse = tokenService.generateToken(SECTION, "QA.Q4.Same@Test")

        val second: InvitationResponse = tokenService.generateToken(SECTION, "qa.q4.same@test")

        assertEquals(first, second, "the second call answers the pending invitation, field by field")
        assertEquals(1L, liveInvitations("qa.q4.same@test"), "one row per person, not one per call")
    }

    @Test
    fun `a pending invitation for another section is refused naming the pending one`() {
        val email = "qa.q4.s7.other-section@banda.test"
        tokenService.generateToken(SECTION, email)

        val refused = assertThrows(InvalidRequestException::class.java) {
            tokenService.generateToken(OTHER_SECTION, email)
        }

        assertEquals(
            "An invitation for $email is already pending for the QA Q4 Link section",
            refused.message
        )
        assertEquals(1L, liveInvitations(email), "the refused invitation creates no row")
    }

    /**
     * Only the unused rows count as live: a consumed invitation is history, and the address may
     * be invited again once its first invitation has been used.
     */
    private fun liveInvitations(email: String): Long = jdbc.queryForObject(
        "SELECT count(*) FROM token WHERE lower(invitee_email) = lower(?) AND used_at IS NULL",
        Long::class.java,
        email
    )!!

    private companion object {
        const val SECTION = 970_101L
        const val OTHER_SECTION = 970_102L
        const val ISSUER_PERSON = 971_101L
        const val MEMBER_PERSON = 971_102L
        const val ISSUER = 972_101L
        const val ACCOUNT = 972_102L
        const val ISSUER_EMAIL = "qa.q4.s7.issuer@banda.test"
    }
}
