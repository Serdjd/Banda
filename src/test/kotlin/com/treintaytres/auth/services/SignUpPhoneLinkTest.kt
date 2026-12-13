package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.repositories.TokenRepository
import com.treintaytres.inventory.dtos.PersonUpsertRequest
import com.treintaytres.inventory.services.PersonService
import jakarta.persistence.EntityManager
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Limit
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.annotation.Transactional

/**
 * Registration attaches the account to the member an administrator already created (QA-B07).
 *
 * The owner's rule, verbatim: «él crea las personas con teléfono y, cuando se registren, les pida
 * el teléfono y automáticamente se linkee el usuario con la persona que ya tenía creada». The
 * service used to create a member from the signup payload instead, so every registration left a
 * duplicate person and the account attached to a row nobody had reviewed.
 */
@SpringBootTest
@Transactional
class SignUpPhoneLinkTest {

    @Autowired
    private lateinit var authenticationService: AuthenticationService

    @Autowired
    private lateinit var personService: PersonService

    @Autowired
    private lateinit var tokenRepository: TokenRepository

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var entityManager: EntityManager

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP, "Link Section")
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            MEMBER, "QA Link Member", "$MEMBER_PHONE_SPACED", GROUP
        )
        // The invitation needs an issuer, and the column is NOT NULL. The issuer gets its own member:
        // `user.person_id` is unique, so a login sitting on the member under test would trip it.
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            ISSUER_PERSON, "QA Issuer", "699 000 111", GROUP
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST('ADMIN' AS role), true, ?)",
            ISSUER, "issuer@link.test", ISSUER_PERSON
        )
    }

    @Test
    fun `a registration whose phone matches an existing member links to that member`() {
        val email = "linker@link.test"

        val (user, _) = authenticationService.signUp(request(email, MEMBER_PHONE_DIGITS), invitationFor(email))
        entityManager.flush()

        assertEquals(
            MEMBER,
            user.person.id,
            "the account attaches to the member the administrator created, not to a new row"
        )
        assertEquals(
            1L,
            countMembersWithDigits(MEMBER_PHONE_DIGITS),
            "registration must not create a second member with the same phone"
        )
    }

    @Test
    fun `a registration with a phone nobody has creates the member and the account`() {
        val email = "unknown@link.test"
        val membersBefore = countMembers()

        val (user, _) = authenticationService.signUp(request(email, NOBODY_PHONE), invitationFor(email))
        entityManager.flush()

        assertEquals(
            membersBefore + 1,
            countMembers(),
            "the member the owner did not create is created by the registration"
        )
        val member = user.person
        assertEquals(NOBODY_PHONE, member.phone)
        assertEquals("QA Registro", member.fullName, "named from what the registration declared")
        assertEquals(GROUP, member.group.id, "and placed in the section the invitation names")
        assertEquals(
            1L,
            countMembersWithDigits(NOBODY_PHONE),
            "exactly one member holds that phone"
        )
        assertEquals(user.id, userByEmail(email), "the account is the one just created")
    }

    @Test
    fun `two members sharing a phone refuse the registration instead of picking one`() {
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            MEMBER + 2, "QA Link Twin", "$MEMBER_PHONE_DASHED", GROUP
        )
        val email = "twin@link.test"

        val refused = assertThrows(InvalidRequestException::class.java) {
            authenticationService.signUp(request(email, MEMBER_PHONE_DIGITS), invitationFor(email))
        }

        assertEquals(
            "More than one member is registered with phone $MEMBER_PHONE_DIGITS; an administrator has to " +
                "leave one of them with that phone before the account is registered",
            refused.message
        )
        assertEquals(null, userByEmail(email))
    }

    @Test
    fun `a member who already has an account is refused instead of tripping the constraint`() {
        val email = "second@link.test"
        val (first, _) = authenticationService.signUp(request("first@link.test", MEMBER_PHONE_DIGITS), invitationFor("first@link.test"))
        entityManager.flush()
        assertEquals(MEMBER, first.person.id, "the first registration links to the member")

        val refused = assertThrows(InvalidRequestException::class.java) {
            authenticationService.signUp(request(email, MEMBER_PHONE_DIGITS), invitationFor(email))
        }

        assertEquals(
            "The member registered with phone $MEMBER_PHONE_DIGITS already has an account",
            refused.message
        )
        assertEquals(null, userByEmail(email), "and the second account is not created")
        assertEquals(
            1L,
            countAccountsOnMember(MEMBER),
            "the member keeps exactly one account: `user.person_id` is unique"
        )
    }

    @Test
    fun `a member cannot be created with a phone another member already has`() {
        val refused = assertThrows(IllegalArgumentException::class.java) {
            personService.createPerson(personRequest("QA Duplicate", MEMBER_PHONE_DIGITS))
        }

        assertEquals("Person phone $MEMBER_PHONE_DIGITS is already used by another member", refused.message)
    }

    @Test
    fun `a member keeps a phone they already have, and cannot move onto another member's`() {
        val kept = personService.updatePerson(MEMBER, personRequest("QA Link Member", MEMBER_PHONE_SPACED))
        assertEquals(MEMBER_PHONE_SPACED, kept.phone, "re-saving a member keeps their own phone")

        val other = personService.createPerson(personRequest("QA Other", FREE_PHONE))
        val refused = assertThrows(IllegalArgumentException::class.java) {
            personService.updatePerson(other.id, personRequest("QA Other", MEMBER_PHONE_DIGITS))
        }
        assertEquals(
            "Person phone $MEMBER_PHONE_DIGITS is already used by another member",
            refused.message
        )
    }

    private fun personRequest(fullName: String, phone: String) =
        PersonUpsertRequest(
            fullName = fullName,
            groupId = GROUP,
            phone = phone,
            federated = false,
            tagIds = emptySet(),
            playedInstrumentTypeIds = emptySet()
        )

    private fun request(email: String, phone: String) = RegisterUserRequest(
        email = email,
        password = "registration-password",
        username = "QA",
        surnames = "Registro",
        invitationToken = UUID.randomUUID().toString(),
        phone = phone,
        playedInstrumentTypeIds = emptySet()
    )

    private fun invitationFor(email: String): Token {
        val token = UUID.randomUUID()
        jdbc.update(
            "INSERT INTO token (token, created_by, group_id, invitee_email) VALUES (?, ?, ?, ?)",
            token, ISSUER, GROUP, email
        )
        entityManager.flush()
        return tokenRepository.findTokenByToken(token, Limit.of(1)).firstOrNull()
            ?: throw IllegalStateException("invitation not stored")
    }

    private fun countMembers(): Long =
        jdbc.queryForObject("SELECT count(*) FROM person", Long::class.java)!!

    private fun countMembersWithDigits(digits: String): Long = jdbc.queryForObject(
        "SELECT count(*) FROM person WHERE regexp_replace(phone, '[^0-9]', '', 'g') = ?",
        Long::class.java,
        digits
    )!!

    private fun countAccountsOnMember(personId: Long): Long = jdbc.queryForObject(
        "SELECT count(*) FROM \"user\" WHERE person_id = ?",
        Long::class.java,
        personId
    )!!

    private fun userByEmail(email: String): Long? = jdbc.query(
        "SELECT id FROM \"user\" WHERE email = ?",
        { rs, _ -> rs.getLong("id") },
        email
    ).firstOrNull()

    private companion object {
        const val GROUP = 960_001L
        const val MEMBER = 961_001L
        const val ISSUER = 962_001L
        const val ISSUER_PERSON = 961_002L

        // Fixtures the database cannot already hold: the suite runs against a shared database with
        // live members in it, so a hard-coded phone would match somebody else's row.
        const val MEMBER_PHONE_SPACED = "699 111 222"
        const val MEMBER_PHONE_DASHED = "699-111-222"
        const val MEMBER_PHONE_DIGITS = "699111222"
        const val NOBODY_PHONE = "699333444"
        const val FREE_PHONE = "699555666"
    }
}
