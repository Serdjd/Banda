package com.treintaytres.auth.services

import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.context.WebApplicationContext

/**
 * S2: the signup chooses the section when the person has no member record yet.
 *
 * The owner's decision, verbatim: «El registro pide la sección». An invitation may carry no group;
 * the member created by the registration then takes the section the signup chose. A member the
 * administrator already created keeps the section it has and is linked by phone, whatever section
 * either the invitation or the signup names.
 *
 * The request goes through the real controller, token validation and exception advice, so the
 * status and the `detail` are the ones the client reads.
 */
@SpringBootTest
@Transactional
class SignUpSectionChoiceTest {

    @Autowired
    private lateinit var webApplicationContext: WebApplicationContext

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        mvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build()

        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", SECTION, "QA Signup Section")
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", OTHER_SECTION, "QA Signup Other")
        jdbc.update(
            "INSERT INTO \"group\" (id, name, active) VALUES (?, ?, false)",
            INACTIVE_SECTION, "QA Signup Inactive"
        )
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            ISSUER_PERSON, "QA Signup Issuer", "694 000 111", SECTION
        )
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST('ADMIN' AS role), true, ?)",
            ISSUER, ISSUER_EMAIL, ISSUER_PERSON
        )
        // The member the administrator already created, with its own section.
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            LINKED_MEMBER, "QA Signup Linked Member", "694 222 333", SECTION
        )
    }

    @Test
    fun `a new member takes the section chosen at signup when the invitation has no group`() {
        val email = "qa.signup.section@banda.test"
        val token = invitationFor(email, null)

        performSignup(email, token, phone = NEW_PHONE, groupId = OTHER_SECTION)
            .andExpect(status().isOk)

        assertEquals(
            OTHER_SECTION,
            storedMemberGroupByDigits(NEW_PHONE),
            "the member the registration creates takes the section the signup chose"
        )
        assertEquals(1L, membersWithDigits(NEW_PHONE))
    }

    @Test
    fun `a new member takes the invitation section when the invitation names one`() {
        val email = "qa.signup.invitation.section@banda.test"
        val token = invitationFor(email, SECTION)

        performSignup(email, token, phone = NEW_PHONE, groupId = OTHER_SECTION)
            .andExpect(status().isOk)

        assertEquals(
            SECTION,
            storedMemberGroupByDigits(NEW_PHONE),
            "the invitation's section is the one the invitation was issued for"
        )
    }

    @Test
    fun `an existing member linked by phone keeps its section when the signup names another`() {
        val email = "qa.signup.linked@banda.test"
        val token = invitationFor(email, null)

        performSignup(email, token, phone = LINKED_PHONE_DIGITS, groupId = OTHER_SECTION)
            .andExpect(status().isOk)

        assertEquals(LINKED_MEMBER, userPersonByEmail(email), "the account links to the existing member")
        assertEquals(
            SECTION,
            storedMemberGroup(LINKED_MEMBER),
            "the administrator's section wins over the section the signup named"
        )
        assertEquals(1L, membersWithDigits(LINKED_PHONE_DIGITS), "no second member is created")
    }

    @Test
    fun `an existing member linked by phone keeps its section when the invitation names another`() {
        val email = "qa.signup.linked.invitation@banda.test"
        val token = invitationFor(email, OTHER_SECTION)

        performSignup(email, token, phone = LINKED_PHONE_DIGITS, groupId = null)
            .andExpect(status().isOk)

        assertEquals(LINKED_MEMBER, userPersonByEmail(email))
        assertEquals(
            SECTION,
            storedMemberGroup(LINKED_MEMBER),
            "the existing member's section is never overwritten by the invitation"
        )
    }

    @Test
    fun `a new member with neither an invitation section nor a chosen section answers 400`() {
        val email = "qa.signup.no.section@banda.test"
        val token = invitationFor(email, null)

        performSignup(email, token, phone = NEW_PHONE, groupId = null)
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(
                jsonPath("$.detail").value(
                    "No member with phone $NEW_PHONE exists yet, so the registration must choose a section"
                )
            )

        assertEquals(0L, membersWithDigits(NEW_PHONE), "a refused registration creates no member")
        assertNull(userByEmail(email), "and no account")
        assertNull(usedAt(token), "and leaves the invitation unused")
    }

    @Test
    fun `a new member naming an unknown section answers 400`() {
        val email = "qa.signup.unknown.section@banda.test"
        val token = invitationFor(email, null)

        performSignup(email, token, phone = NEW_PHONE, groupId = 999_999L)
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.detail").value("The chosen section 999999 does not exist"))

        assertEquals(0L, membersWithDigits(NEW_PHONE))
        assertNull(userByEmail(email))
        assertNull(usedAt(token))
    }

    @Test
    fun `a new member naming an inactive section answers 400`() {
        val email = "qa.signup.inactive.section@banda.test"
        val token = invitationFor(email, null)

        performSignup(email, token, phone = NEW_PHONE, groupId = INACTIVE_SECTION)
            .andExpect(status().isBadRequest)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.detail").value("The chosen section QA Signup Inactive is not active"))

        assertEquals(0L, membersWithDigits(NEW_PHONE))
        assertNull(userByEmail(email))
        assertNull(usedAt(token))
    }

    private fun performSignup(
        email: String,
        token: UUID,
        phone: String,
        groupId: Long?
    ) = mvc.perform(
        post("/auth/signup")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body(email, token, phone, groupId))
    )

    private fun body(email: String, token: UUID, phone: String, groupId: Long?): String {
        val section = groupId?.let { ""","groupId":$it""" }.orEmpty()
        return """{"email":"$email","password":"registration-password","username":"QA","surnames":"Registro",""" +
            """"invitationToken":"$token","phone":"$phone","playedInstrumentTypeIds":[]$section}"""
    }

    private fun invitationFor(email: String, groupId: Long?): UUID {
        val token = UUID.randomUUID()
        jdbc.update(
            "INSERT INTO token (token, created_by, group_id, invitee_email) VALUES (?, ?, ?, ?)",
            token, ISSUER, groupId, email
        )
        return token
    }

    private fun storedMemberGroupByDigits(digits: String): Long? = jdbc.query(
        "SELECT group_id FROM person WHERE regexp_replace(phone, '[^0-9]', '', 'g') = ?",
        { resultSet, _ -> resultSet.getLong("group_id") },
        digits
    ).singleOrNull()

    private fun storedMemberGroup(personId: Long): Long? = jdbc.query(
        "SELECT group_id FROM person WHERE id = ?",
        { resultSet, _ -> resultSet.getLong("group_id") },
        personId
    ).singleOrNull()

    private fun membersWithDigits(digits: String): Long = jdbc.queryForObject(
        "SELECT count(*) FROM person WHERE regexp_replace(phone, '[^0-9]', '', 'g') = ?",
        Long::class.java,
        digits
    )!!

    private fun userByEmail(email: String): Long? = jdbc.query(
        "SELECT id FROM \"user\" WHERE email = ?",
        { resultSet, _ -> resultSet.getLong("id") },
        email
    ).firstOrNull()

    private fun userPersonByEmail(email: String): Long? = jdbc.query(
        "SELECT person_id FROM \"user\" WHERE email = ?",
        { resultSet, _ -> resultSet.getLong("person_id") },
        email
    ).firstOrNull()

    private fun usedAt(token: UUID): Any? = jdbc.query(
        "SELECT used_at FROM token WHERE token = ?",
        { resultSet, _ -> resultSet.getTimestamp("used_at") },
        token
    ).singleOrNull()

    private companion object {
        const val SECTION = 980_501L
        const val OTHER_SECTION = 980_502L
        const val INACTIVE_SECTION = 980_503L
        const val ISSUER_PERSON = 981_501L
        const val LINKED_MEMBER = 981_502L
        const val ISSUER = 982_501L
        const val ISSUER_EMAIL = "qa.signup.section.issuer@banda.test"
        const val NEW_PHONE = "694444555"
        const val LINKED_PHONE_DIGITS = "694222333"
    }
}
