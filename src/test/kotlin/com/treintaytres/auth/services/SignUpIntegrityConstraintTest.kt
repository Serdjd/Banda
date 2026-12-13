package com.treintaytres.auth.services

import com.treintaytres.auth.controllers.AuthenticationController
import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import java.util.UUID
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.jdbc.core.JdbcTemplate

/**
 * S8, observed live on 2026-12-13: an invitation for an address that already has an account,
 * followed by a signup with a valid token and a free phone, answered **500** with
 * `duplicate key value violates unique constraint "users_email"`.
 *
 * The database constraint is what answers here — the service's own check only covers the member
 * that already has an account — so the test drives the real controller, the real service and a
 * committing transaction, exactly as the request did. It is not `@Transactional`: the session is
 * aborted by the failing insert, so the "nothing was written" assertions can only be read from a
 * transaction of their own. Every row it seeds carries a value nobody can hold and is removed
 * afterwards, in foreign-key order.
 */
@SpringBootTest
class SignUpIntegrityConstraintTest {

    @Autowired
    private lateinit var controller: AuthenticationController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var invitationId: UUID

    @BeforeEach
    fun seed() {
        jdbc.update(
            "INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true) ON CONFLICT (id) DO NOTHING",
            SECTION, "QA Q4 Taken Address"
        )
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) " +
                "VALUES (?, ?, ?, false, ?) ON CONFLICT (id) DO NOTHING",
            MEMBER, "QA Q4 Taken Member", "960 000 444", SECTION
        )
        // The address the invitation was issued for is already used by an account whose member is
        // somebody else, so only the `users_email` constraint can refuse the registration.
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST('MUSICIAN' AS role), true, NULL) " +
                "ON CONFLICT (id) DO NOTHING",
            TAKEN_ACCOUNT, EMAIL
        )
        // A leftover live invitation for the same address from an interrupted run would make the
        // assertions read somebody else's row, so the fixture owns that address outright.
        jdbc.update("DELETE FROM token WHERE lower(invitee_email) = lower(?)", EMAIL)

        invitationId = UUID.randomUUID()
        jdbc.update(
            "INSERT INTO token (id, token, created_by, group_id, invitee_email) VALUES (?, ?, ?, ?, ?)",
            INVITATION, invitationId, TAKEN_ACCOUNT, SECTION, EMAIL
        )
    }

    @AfterEach
    fun removeFixtures() {
        jdbc.update(
            "DELETE FROM refresh_token WHERE user_id IN (SELECT id FROM \"user\" WHERE email = ?)",
            EMAIL
        )
        jdbc.update("DELETE FROM token WHERE lower(invitee_email) = lower(?)", EMAIL)
        jdbc.update("DELETE FROM \"user\" WHERE id = ?", TAKEN_ACCOUNT)
        jdbc.update("DELETE FROM person WHERE id = ?", MEMBER)
        jdbc.update("DELETE FROM \"group\" WHERE id = ?", SECTION)
    }

    @Test
    fun `an address another account already uses answers 400 and leaves the invitation unused`() {
        val response = controller.register(request())

        assertEquals(HttpStatus.BAD_REQUEST, response.statusCode)
        assertEquals(
            "An account with email $EMAIL already exists",
            (response.body as ProblemDetail).detail
        )
        assertEquals(1L, accountsFor(EMAIL), "the seeded account stays the only one")
        assertNull(usedAt(), "a refused registration leaves the invitation unused")
    }

    private fun request() = RegisterUserRequest(
        email = EMAIL,
        password = "registration-password",
        username = "QA",
        surnames = "Q4",
        invitationToken = invitationId.toString(),
        phone = PHONE,
        playedInstrumentTypeIds = emptySet()
    )

    private fun accountsFor(email: String): Long = jdbc.queryForObject(
        "SELECT count(*) FROM \"user\" WHERE email = ?",
        Long::class.java,
        email
    )!!

    private fun usedAt(): Any? = jdbc.query(
        "SELECT used_at FROM token WHERE id = ?",
        { resultSet, _ -> resultSet.getTimestamp("used_at") },
        INVITATION
    ).singleOrNull()

    private companion object {
        const val SECTION = 970_301L
        const val MEMBER = 971_301L
        const val TAKEN_ACCOUNT = 972_301L
        const val INVITATION = 973_301L

        // Fixtures the database cannot already hold. The phone matches the seeded member, so the
        // only thing that can refuse the registration is the address.
        const val EMAIL = "qa.q4.s8.taken@banda.test"
        const val PHONE = "960000444"
    }
}
