package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.responses.InvitationResponse
import com.treintaytres.auth.repositories.TokenRepository
import com.treintaytres.user.models.User
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate

/**
 * S7: "two at once".
 *
 * Both callers are released at the same instant and each one runs the real service in its own
 * transaction, so the two of them race for the same address exactly as two administrators would.
 * The transaction is real, not the test's: the first caller has to *commit* its row before the
 * second can see it, which is what the advisory lock makes happen and what a test-level
 * transaction could not reproduce (a rolled-back insert would be invisible and both would create).
 *
 * The invitation rows are the only thing this class writes that carries state worth worrying
 * about: the address is a fresh uuid per run, so nothing else can read it, and both it and the
 * fixture rows this class seeds are removed afterwards.
 */
@SpringBootTest
class InvitationConcurrencyTest {

    @Autowired
    private lateinit var tokenService: TokenService

    @Autowired
    private lateinit var tokenRepository: TokenRepository

    @Autowired
    private lateinit var transactionManager: PlatformTransactionManager

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var issuer: User
    private lateinit var email: String

    @BeforeEach
    fun seed() {
        jdbc.update(
            "INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true) ON CONFLICT (id) DO NOTHING",
            SECTION, "QA Q4 Concurrent"
        )
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) " +
                "VALUES (?, ?, ?, false, ?) ON CONFLICT (id) DO NOTHING",
            ISSUER_PERSON, "QA Q4 Concurrent Issuer", "960 000 333", SECTION
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST('ADMIN' AS role), true, ?) " +
                "ON CONFLICT (id) DO NOTHING",
            ISSUER, ISSUER_EMAIL, ISSUER_PERSON
        )
        email = "qa.q4.concurrent.${UUID.randomUUID()}@banda.test"
        issuer = User().apply {
            id = ISSUER
            this.email = ISSUER_EMAIL
        }
    }

    @Test
    @Timeout(90)
    fun `two concurrent invitations for one address create one row and answer the same token`() {
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        val answers = arrayOfNulls<Result<InvitationResponse>>(2)
        val executor = Executors.newFixedThreadPool(2)

        try {
            repeat(2) { index ->
                executor.submit {
                    SecurityContextHolder.getContext().authentication =
                        UsernamePasswordAuthenticationToken(issuer, null, emptyList())
                    try {
                        ready.countDown()
                        start.await(20, TimeUnit.SECONDS)
                        answers[index] = runCatching { tokenService.generateToken(SECTION, email) }
                    } finally {
                        SecurityContextHolder.clearContext()
                    }
                }
            }
            assertTrue(ready.await(20, TimeUnit.SECONDS), "both callers must be waiting")
            start.countDown()
            executor.shutdown()
            assertTrue(
                executor.awaitTermination(60, TimeUnit.SECONDS),
                "both callers must answer instead of blocking on the address lock"
            )
        } finally {
            executor.shutdownNow()
        }

        val invited = answers.map { requireNotNull(it) { "both callers must answer" }.getOrThrow() }
        assertEquals(
            invited[0].token,
            invited[1].token,
            "the second caller must be answered with the invitation the first one stored"
        )
        assertEquals(1L, liveInvitations(), "the address must end with exactly one live invitation")
        assertEquals(
            invited[0].token.toString(),
            storedToken(),
            "the answered token must be the stored one"
        )
    }

    /**
     * The serialisation, proven directly instead of by racing: while somebody else holds the
     * address lock, issuing an invitation for that address must not get as far as reading it. Both
     * the lock and the decision run in the service's own transaction, so the answer can only arrive
     * once the holder commits.
     */
    @Test
    @Timeout(120)
    fun `issuing an invitation waits for the address lock instead of reading ahead of it`() {
        val acquired = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        val transactions = TransactionTemplate(transactionManager)

        try {
            val holder = executor.submit {
                transactions.executeWithoutResult {
                    tokenRepository.lockInvitationFor(email)
                    acquired.countDown()
                    check(release.await(60, TimeUnit.SECONDS)) {
                        "the test never released the address lock"
                    }
                }
            }
            assertTrue(acquired.await(30, TimeUnit.SECONDS), "the holder must take the address lock")

            val caller = executor.submit(
                Callable {
                    SecurityContextHolder.getContext().authentication =
                        UsernamePasswordAuthenticationToken(issuer, null, emptyList())
                    try {
                        tokenService.generateToken(SECTION, email)
                    } finally {
                        SecurityContextHolder.clearContext()
                    }
                }
            )

            Thread.sleep(750)
            assertFalse(
                caller.isDone,
                "issuing an invitation must wait for the address lock, not read the address ahead of it"
            )

            release.countDown()
            val answered = caller.get(60, TimeUnit.SECONDS)
            holder.get(60, TimeUnit.SECONDS)

            assertEquals(1L, liveInvitations())
            assertEquals(answered.token.toString(), storedToken())
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    /**
     * Removes everything this run created, in foreign-key order. The fixture ids are only this
     * class's, and the address carries a fresh uuid per run, so nothing anybody else reads is
     * touched; seeding is idempotent so an interrupted run heals on the next one instead of
     * colliding with itself.
     */
    @AfterEach
    fun removeFixtures() {
        jdbc.update(
            "DELETE FROM token WHERE lower(invitee_email) = lower(?) OR created_by = ?",
            email, ISSUER
        )
        jdbc.update("DELETE FROM \"user\" WHERE id = ?", ISSUER)
        jdbc.update("DELETE FROM person WHERE id = ?", ISSUER_PERSON)
        jdbc.update("DELETE FROM \"group\" WHERE id = ?", SECTION)
    }

    private fun liveInvitations(): Long = jdbc.queryForObject(
        "SELECT count(*) FROM token WHERE lower(invitee_email) = lower(?) AND used_at IS NULL",
        Long::class.java,
        email
    )!!

    private fun storedToken(): String = jdbc.query(
        "SELECT token FROM token WHERE lower(invitee_email) = lower(?)",
        { resultSet, _ -> resultSet.getString("token") },
        email
    ).singleOrNull().also { assertNotNull(it, "the invitation must be stored") }!!

    private companion object {
        const val SECTION = 970_201L
        const val ISSUER_PERSON = 971_201L
        const val ISSUER = 972_201L
        const val ISSUER_EMAIL = "qa.q4.concurrent.issuer@banda.test"
    }
}
