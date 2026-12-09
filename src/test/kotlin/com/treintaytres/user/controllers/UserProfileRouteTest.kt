package com.treintaytres.user.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional
import java.util.TreeSet

/**
 * Who is calling, as the client needs to know it (S12).
 *
 * The sheet is put in read-only mode for a musician and only the leader of a convoked section
 * may mark, so the profile has to say the role, the person and the section — the same three
 * facts `takeAttendance` checks. `GET /users/` keeps the shape it had: this change adds to the
 * caller's own profile, it does not reshape the staff list.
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
                setOf("id", "name", "email", "role", "personId", "groupId"),
                fieldNames(profile),
                "$role profile fields"
            )
            assertEquals(login, profile.get("id").asLong(), "$role keeps its login id")
            assertEquals(role, profile.get("role").asText(), "the role is answered as stored")
            assertEquals(personId, profile.get("personId").asLong(), "$role names its person")
            assertEquals(SECTION, profile.get("groupId").asLong(), "$role names the person's section")
            assertEquals(personFullName(personId), profile.get("name").asText())
            assertEquals(loginEmail(login), profile.get("email").asText())
        }
    }

    /**
     * The exact bytes each role is answered with.
     *
     * The client reads these six fields by name, so the field set and its order are pinned: a
     * generated type that loses one of them cannot decide `mayMark` or point at the caller's own
     * row.
     */
    @Test
    fun `the profile answers the six fields in that order`() {
        login(NO_PERSON_LOGIN, "profile-nobody@profile.test", "MUSICIAN", null)

        val expected = linkedMapOf(
            ADMIN_LOGIN to """{"id":977001,"name":"Profile Admin","email":"profile-admin@profile.test","role":"ADMIN","personId":976001,"groupId":975001}""",
            LEADER_LOGIN to """{"id":977002,"name":"Profile Líder","email":"profile-leader@profile.test","role":"GROUP_LEADER","personId":976002,"groupId":975001}""",
            MUSICIAN_LOGIN to """{"id":977003,"name":"Profile Músico","email":"profile-musician@profile.test","role":"MUSICIAN","personId":976003,"groupId":975001}""",
            NO_PERSON_LOGIN to """{"id":977004,"name":"profile-nobody@profile.test","email":"profile-nobody@profile.test","role":"MUSICIAN","personId":null,"groupId":null}"""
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
     * S12 adds to the caller's own profile; it does not reshape the staff list.
     *
     * `GET /users/` answers the `User` entity list, and serialising that list has been failing
     * on this mapping before this change: `User.person` is a lazy one-to-one that the mapping
     * leaves uninitialised, so Jackson throws on the first stored login. That failure is
     * observed here, not introduced here — the same request answers the same 500 with the code
     * of the previous commit — and this change neither fixes nor worsens it. The check pins it
     * so a future change to the staff list cannot claim to have kept it.
     */
    @Test
    fun `the staff list is left exactly as it was`() {
        authenticate(ADMIN_LOGIN, Role.ADMIN)

        val result = mvc.perform(get("/users/")).andReturn()

        assertEquals(
            500,
            result.response.status,
            "the pre-existing failure of the entity list, unchanged by the profile fields"
        )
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

    private fun login(id: Long, email: String, role: String, personId: Long?) {
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST(? AS role), true, ?)",
            id, email, role, personId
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
    }
}
