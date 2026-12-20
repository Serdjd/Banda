package com.treintaytres.user.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import java.util.TreeSet

/**
 * Who is calling, as the client needs to know it (S12).
 *
 * The sheet is put in read-only mode for a musician and only the leader of a convoked section
 * may mark, so the profile has to say the role, the person and the section — the same three
 * facts `takeAttendance` checks. The staff list answers the same shape, because a screen that
 * lists people needs the same three facts without one profile request per row.
 */
@SpringBootTest
@Transactional
class UserProfileRouteTest {

    @Autowired
    private lateinit var controller: UserController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", SECTION, "Profile Section")

        person(ADMIN_PERSON, "Profile Admin")
        person(LEADER_PERSON, "Profile Líder")
        person(MUSICIAN_PERSON, "Profile Músico")

        login(ADMIN_LOGIN, "profile-admin@profile.test", "ADMIN", ADMIN_PERSON)
        login(LEADER_LOGIN, "profile-leader@profile.test", "GROUP_LEADER", LEADER_PERSON)
        login(MUSICIAN_LOGIN, "profile-musician@profile.test", "MUSICIAN", MUSICIAN_PERSON)

        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
    }

    @AfterEach
    fun clearState() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `the profile states the role, the person and the section of each caller`() {
        listOf(
            Triple(ADMIN_LOGIN, "ADMIN", ADMIN_PERSON),
            Triple(LEADER_LOGIN, "GROUP_LEADER", LEADER_PERSON),
            Triple(MUSICIAN_LOGIN, "MUSICIAN", MUSICIAN_PERSON)
        ).forEach { (login, role, personId) ->
            // The principal is deliberately signed in with another role: what the profile
            // answers is the stored one, not the one the token carries.
            authenticate(login, Role.MUSICIAN)

            val profile = me()

            assertEquals(
                setOf("id", "name", "email", "role", "active", "personId", "groupId"),
                fieldNames(profile),
                "$role profile fields"
            )
            assertEquals(login, profile.get("id").asLong(), "$role keeps its login id")
            assertEquals(role, profile.get("role").asText(), "the role is answered as stored")
            assertTrue(profile.get("active").asBoolean(), "$role is an active account")
            assertEquals(personId, profile.get("personId").asLong(), "$role names its person")
            assertEquals(SECTION, profile.get("groupId").asLong(), "$role names the person's section")
            assertEquals(personFullName(personId), profile.get("name").asText())
            assertEquals(loginEmail(login), profile.get("email").asText())
        }
    }

    /**
     * The exact bytes each role is answered with.
     *
     * The client reads these seven fields by name, so the field set and its order are pinned: a
     * generated type that loses one of them cannot decide `mayMark` or point at the caller's own
     * row.
     */
    @Test
    fun `the profile answers the seven fields in that order`() {
        login(NO_PERSON_LOGIN, "profile-nobody@profile.test", "MUSICIAN", null)

        val expected = linkedMapOf(
            ADMIN_LOGIN to """{"id":977001,"name":"Profile Admin","email":"profile-admin@profile.test","role":"ADMIN","active":true,"personId":976001,"groupId":975001}""",
            LEADER_LOGIN to """{"id":977002,"name":"Profile Líder","email":"profile-leader@profile.test","role":"GROUP_LEADER","active":true,"personId":976002,"groupId":975001}""",
            MUSICIAN_LOGIN to """{"id":977003,"name":"Profile Músico","email":"profile-musician@profile.test","role":"MUSICIAN","active":true,"personId":976003,"groupId":975001}""",
            NO_PERSON_LOGIN to """{"id":977004,"name":"profile-nobody@profile.test","email":"profile-nobody@profile.test","role":"MUSICIAN","active":true,"personId":null,"groupId":null}"""
        )

        expected.forEach { (login, json) ->
            authenticate(login, Role.valueOf(roleOf(login)))

            val result: MvcResult = mvc.perform(get("/users/me")).andExpect(status().isOk).andReturn()

            assertEquals(json, result.response.contentAsString, "GET /users/me for login $login")
        }
    }

    @Test
    fun `an account with no linked person answers null person and null section`() {
        login(NO_PERSON_LOGIN, "profile-nobody@profile.test", "MUSICIAN", null)
        authenticate(NO_PERSON_LOGIN, Role.MUSICIAN)

        val profile = me()

        assertTrue(profile.get("personId").isNull, "no person means personId: null, got $profile")
        assertTrue(profile.get("groupId").isNull, "and no section either, got $profile")
        assertEquals("MUSICIAN", profile.get("role").asText(), "the role is still known")
    }

    /**
     * The staff list answers people, not entities.
     *
     * It failed on every request before this: `User.person` is a lazy `lateinit` that nobody
     * initialises for an account with no linked person, and the entity graph nests `person` and
     * `Person.user` forever. It now answers the profile shape, so a screen reads the role of
     * everybody without one profile request per row.
     */
    @Test
    fun `the staff list answers every login in the profile shape`() {
        // Inserted here and not in the shared seed: the other tests seed this same login in their
        // own bodies, and the email is unique, so seeding it twice in one transaction collides.
        login(NO_PERSON_LOGIN, "profile-nobody@profile.test", "MUSICIAN", null)
        authenticate(ADMIN_LOGIN, Role.ADMIN)

        val result = mvc.perform(get("/users/")).andExpect(status().isOk).andReturn()
        val rows = jacksonObjectMapper().readTree(result.response.contentAsString)

        // The suite shares one database, so other logins may exist: the check is that every row
        // this test seeded is answered, not that nothing else is.
        assertTrue(
            rows.map { row -> row.get("id").asLong() }.toSet()
                .containsAll(setOf(ADMIN_LOGIN, LEADER_LOGIN, MUSICIAN_LOGIN, NO_PERSON_LOGIN)),
            "every stored login, the one nobody linked to a person included"
        )
        rows.forEach { row ->
            assertEquals(
                setOf("id", "name", "email", "role", "active", "personId", "groupId"),
                fieldNames(row),
                "the staff list speaks the same shape as the caller's own profile"
            )
        }

        val leader = rows.single { row -> row.get("id").asLong() == LEADER_LOGIN }
        assertEquals("GROUP_LEADER", leader.get("role").asText())
        assertEquals(LEADER_PERSON, leader.get("personId").asLong())
        assertEquals(SECTION, leader.get("groupId").asLong())

        val orphan = rows.single { row -> row.get("id").asLong() == NO_PERSON_LOGIN }
        assertEquals("MUSICIAN", orphan.get("role").asText())
        assertTrue(orphan.get("personId").isNull, "an account with no person has no person id")
        assertTrue(orphan.get("groupId").isNull, "and no section")
        assertEquals(
            orphan.get("email").asText(),
            orphan.get("name").asText(),
            "a login nobody linked to a person is named by its email instead of a blank row"
        )
    }

    @Test
    fun `only an admin reads the staff list`() {
        listOf(LEADER_LOGIN to Role.GROUP_LEADER, MUSICIAN_LOGIN to Role.MUSICIAN).forEach { (login, role) ->
            authenticate(login, role)

            mvc.perform(get("/users/"))
                .andExpect(status().isForbidden)
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        }

        authenticate(ADMIN_LOGIN, Role.ADMIN)

        mvc.perform(get("/users/")).andExpect(status().isOk)
    }

    @Test
    fun `the staff list answers active for a live login and inactive for a deactivated one`() {
        login(INACTIVE_LOGIN, "profile-inactive@profile.test", "MUSICIAN", null, active = false)
        authenticate(ADMIN_LOGIN, Role.ADMIN)

        val result = mvc.perform(get("/users/")).andExpect(status().isOk).andReturn()
        val rows = jacksonObjectMapper().readTree(result.response.contentAsString)
        val active = rows.single { row -> row.get("id").asLong() == ADMIN_LOGIN }
        val inactive = rows.single { row -> row.get("id").asLong() == INACTIVE_LOGIN }

        assertTrue(active.get("active").isBoolean, "the flag is answered as a boolean")
        assertTrue(active.get("active").asBoolean(), "an active account is answered active: true")
        assertFalse(inactive.get("active").asBoolean(), "a deactivated account is answered active: false")
    }

    private fun roleOf(login: Long): String = when (login) {
        ADMIN_LOGIN -> "ADMIN"
        LEADER_LOGIN -> "GROUP_LEADER"
        else -> "MUSICIAN"
    }

    private fun me(): JsonNode {
        val result: MvcResult = mvc.perform(get("/users/me")).andExpect(status().isOk).andReturn()
        return jacksonObjectMapper().readTree(result.response.contentAsString)
    }

    private fun fieldNames(node: JsonNode): Set<String> {
        val names = TreeSet<String>()
        node.fieldNames().forEachRemaining { names.add(it) }
        return names
    }

    private fun person(id: Long, fullName: String) {
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            id, fullName, "600000000", SECTION
        )
    }

    private fun login(id: Long, email: String, role: String, personId: Long?, active: Boolean = true) {
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST(? AS role), ?, ?)",
            id, email, role, active, personId
        )
    }

    private fun personFullName(personId: Long): String =
        jdbc.queryForObject("SELECT fullname FROM person WHERE id = ?", String::class.java, personId)!!

    private fun loginEmail(loginId: Long): String =
        jdbc.queryForObject("SELECT email FROM \"user\" WHERE id = ?", String::class.java, loginId)!!

    private fun authenticate(loginId: Long, role: Role) {
        val user = User().apply {
            id = loginId
            email = "profile@profile.test"
            this.role = role
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
    }

    private companion object {
        const val SECTION = 975_001L

        const val ADMIN_PERSON = 976_001L
        const val LEADER_PERSON = 976_002L
        const val MUSICIAN_PERSON = 976_003L

        const val ADMIN_LOGIN = 977_001L
        const val LEADER_LOGIN = 977_002L
        const val MUSICIAN_LOGIN = 977_003L
        const val NO_PERSON_LOGIN = 977_004L
        const val INACTIVE_LOGIN = 977_005L
    }
}
