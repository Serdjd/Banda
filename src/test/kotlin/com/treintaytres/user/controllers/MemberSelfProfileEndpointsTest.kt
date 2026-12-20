package com.treintaytres.user.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.controllers.AuthenticationController
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.auth.services.AuthenticationService
import com.treintaytres.auth.services.JwtService
import com.treintaytres.auth.services.RefreshTokenService
import com.treintaytres.auth.services.TokenService
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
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
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional

/**
 * `PUT /members/me/profile` (S2): the caller edits their own name, phone and email.
 *
 * Every refusal is asserted on both sides — the answer and the stored rows — because a 400
 * that still stored a field is the failure validating before mutating exists to prevent. The
 * last test proves the session survives an email change: the access token names the caller's
 * email, so the refresh flow tied to the user id must issue a token for the new address.
 */
@SpringBootTest
@Transactional
class MemberSelfProfileEndpointsTest {

    @Autowired
    private lateinit var controller: MemberProfileController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    @Autowired
    private lateinit var refreshTokenService: RefreshTokenService

    @Autowired
    private lateinit var authenticationService: AuthenticationService

    @Autowired
    private lateinit var jwtService: JwtService

    @Autowired
    private lateinit var tokenService: TokenService

    @Autowired
    private lateinit var userRepository: UserRepository

    @Autowired
    private lateinit var userDetailsService: UserDetailsService

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        section(GROUP_ID, "Sección Propia")
        member(PERSON_SELF, "Persona Propia", "600 111 222", "photos/self.png")
        member(PERSON_OTHER, "Persona Ajena", "600 777 321", null)

        actor(USER_SELF, "self@own.test", Role.MUSICIAN, PERSON_SELF)
        actor(USER_OTHER, "other@own.test", Role.MUSICIAN, PERSON_OTHER)
        actor(USER_WITHOUT_PERSON, "no-person@own.test", Role.MUSICIAN, null)

        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `the member updates their name, phone and email in one write and reads them back`() {
        authenticateAs(USER_SELF, PERSON_SELF, Role.MUSICIAN)

        val answered = bodyOf(
            performPut(
                mapOf(
                    "fullName" to "  Persona Renombrada  ",
                    "phone" to " 600333444 ",
                    "email" to " nueva@own.test ",
                )
            ),
            200
        )

        assertEquals(PERSON_SELF, answered.get("id").asLong())
        assertEquals("Persona Renombrada", answered.get("fullName").asText(), "the name is stored trimmed")
        assertEquals("nueva@own.test", answered.get("email").asText(), "the answer carries the new account email")
        assertEquals("photos/self.png", answered.get("photoPath").asText(), "the photo is untouched")

        assertEquals("Persona Renombrada", storedFullName(PERSON_SELF))
        assertEquals("600333444", storedPhone(PERSON_SELF))
        assertEquals("nueva@own.test", storedEmail(USER_SELF))

        val readBack = bodyOf(performGet("/members/me/profile"), 200)
        assertEquals(answered, readBack, "the read route answers the same stored profile as the write")
    }

    @Test
    fun `keeps the member's own phone by digits and own email`() {
        authenticateAs(USER_SELF, PERSON_SELF, Role.MUSICIAN)

        val answered = bodyOf(
            performPut(
                mapOf(
                    "fullName" to "Persona Propia",
                    "phone" to "600111222",
                    "email" to "self@own.test",
                )
            ),
            200
        )

        assertEquals("Persona Propia", answered.get("fullName").asText())
        assertEquals("600111222", storedPhone(PERSON_SELF), "the member's own phone is not a duplicate of themselves")
        assertEquals("self@own.test", storedEmail(USER_SELF), "keeping the own email is allowed")
    }

    @Test
    fun `a blank name is refused and changes nothing`() {
        authenticateAs(USER_SELF, PERSON_SELF, Role.MUSICIAN)

        val refusal = bodyOf(
            performPut(mapOf("fullName" to "   ", "phone" to "600333444", "email" to "nueva@own.test")),
            400
        )

        assertBadRequest(refusal, "Person name must not be blank")
        assertStoredUnchanged()
    }

    @Test
    fun `a blank phone is refused and changes nothing`() {
        authenticateAs(USER_SELF, PERSON_SELF, Role.MUSICIAN)

        val refusal = bodyOf(
            performPut(mapOf("fullName" to "Persona Renombrada", "phone" to "   ", "email" to "nueva@own.test")),
            400
        )

        assertBadRequest(refusal, "Person phone must not be blank")
        assertStoredUnchanged()
    }

    @Test
    fun `a phone longer than the column is refused and changes nothing`() {
        authenticateAs(USER_SELF, PERSON_SELF, Role.MUSICIAN)

        val refusal = bodyOf(
            performPut(
                mapOf(
                    "fullName" to "Persona Renombrada",
                    "phone" to "6003334445555",
                    "email" to "nueva@own.test",
                )
            ),
            400
        )

        assertBadRequest(refusal, "Person phone must not exceed 12 characters")
        assertStoredUnchanged()
    }

    @Test
    fun `a phone used by another member is refused by digits and changes nothing`() {
        authenticateAs(USER_SELF, PERSON_SELF, Role.MUSICIAN)

        val refusal = bodyOf(
            performPut(mapOf("fullName" to "Persona Renombrada", "phone" to "600777321", "email" to "nueva@own.test")),
            400
        )

        assertBadRequest(refusal, "Person phone 600777321 is already used by another member")
        assertStoredUnchanged()
    }

    @Test
    fun `an invalid email is refused and changes nothing`() {
        authenticateAs(USER_SELF, PERSON_SELF, Role.MUSICIAN)

        val refusal = bodyOf(
            performPut(mapOf("fullName" to "Persona Renombrada", "phone" to "600333444", "email" to "sin-formato")),
            400
        )

        assertBadRequest(refusal, "The email sin-formato is not a valid email address")
        assertStoredUnchanged()
    }

    @Test
    fun `an email used by another user is refused and changes nothing`() {
        authenticateAs(USER_SELF, PERSON_SELF, Role.MUSICIAN)

        val refusal = bodyOf(
            performPut(mapOf("fullName" to "Persona Renombrada", "phone" to "600333444", "email" to "other@own.test")),
            400
        )

        assertBadRequest(refusal, "An account with email other@own.test already exists")
        assertStoredUnchanged()
    }

    @Test
    fun `a caller without a linked member gets a client error instead of a server error`() {
        authenticateAs(USER_WITHOUT_PERSON, null, Role.MUSICIAN)

        val refusal = bodyOf(
            performPut(mapOf("fullName" to "Persona Renombrada", "phone" to "600333444", "email" to "nueva@own.test")),
            404
        )

        assertEquals(404, refusal.get("status").asInt())
        assertEquals("Not Found", refusal.get("title").asText())
        assertEquals(
            "The authenticated user has no member profile, so there is no profile to update",
            refusal.get("detail").asText()
        )
        assertEquals(
            "The requested resource does not exist",
            refusal.get("properties").get("description").asText()
        )
    }

    @Test
    fun `after changing the email the existing refresh token rotates into a usable token for the new email`() {
        authenticateAs(USER_SELF, PERSON_SELF, Role.MUSICIAN)
        val existingUser = userRepository.findByPersonId(PERSON_SELF)
            ?: error("the seed must link the account to the member")
        val existingRefreshToken = refreshTokenService.createToken(existingUser, "", "")

        val updated = bodyOf(
            performPut(
                mapOf(
                    "fullName" to "Persona Propia",
                    "phone" to "600 111 222",
                    "email" to "nueva-sesion@own.test",
                )
            ),
            200
        )
        assertEquals("nueva-sesion@own.test", updated.get("email").asText())

        val refreshed = refreshCredentials(existingRefreshToken)
        val accessToken = refreshed.get("token").asText()
        assertEquals(
            "nueva-sesion@own.test",
            jwtService.extractUserName(accessToken),
            "the rotated access token names the new email, so the session survives the change"
        )
        val reloaded = userDetailsService.loadUserByUsername("nueva-sesion@own.test")
        assertEquals(USER_SELF, (reloaded as User).id, "the new address belongs to the same account")
        assertTrue(
            jwtService.isTokenValid(accessToken, reloaded),
            "the rotated token validates against the account now keyed by the new email"
        )
        assertNotEquals(existingRefreshToken, refreshed.get("refreshToken").asText(), "the refresh token rotates")
    }

    private fun refreshCredentials(refreshToken: String): JsonNode {
        val authMvc = MockMvcBuilders
            .standaloneSetup(AuthenticationController(jwtService, authenticationService, tokenService))
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
        val result = authMvc.perform(
            MockMvcRequestBuilders.post("/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"refreshToken":"$refreshToken"}""")
        ).andReturn()
        assertEquals(200, result.response.status, result.response.contentAsString)
        return jacksonObjectMapper().readTree(result.response.contentAsString)
    }

    private fun assertBadRequest(refusal: JsonNode, expectedDetail: String) {
        assertEquals(400, refusal.get("status").asInt())
        assertEquals("Bad Request", refusal.get("title").asText())
        assertEquals(expectedDetail, refusal.get("detail").asText())
        assertEquals("The request is not valid", refusal.get("properties").get("description").asText())
    }

    private fun assertStoredUnchanged() {
        assertEquals("Persona Propia", storedFullName(PERSON_SELF))
        assertEquals("600 111 222", storedPhone(PERSON_SELF))
        assertEquals("self@own.test", storedEmail(USER_SELF))
        assertEquals("Persona Ajena", storedFullName(PERSON_OTHER))
        assertEquals("600 777 321", storedPhone(PERSON_OTHER))
        assertEquals("other@own.test", storedEmail(USER_OTHER))
    }

    private fun storedFullName(personId: Long): String =
        jdbc.queryForObject("SELECT fullname FROM person WHERE id = ?", String::class.java, personId)!!

    private fun storedPhone(personId: Long): String =
        jdbc.queryForObject("SELECT phone FROM person WHERE id = ?", String::class.java, personId)!!

    private fun storedEmail(userId: Long): String =
        jdbc.queryForObject("SELECT email FROM \"user\" WHERE id = ?", String::class.java, userId)!!

    private fun bodyOf(result: MvcResult, expectedStatus: Int): JsonNode {
        assertEquals(expectedStatus, result.response.status, result.response.contentAsString)
        if (expectedStatus >= 400) {
            assertEquals(
                MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                result.response.contentType,
                "every refusal keeps the handler's problem-detail shape"
            )
        }
        return jacksonObjectMapper().readTree(result.response.contentAsString)
    }

    private fun performGet(path: String, vararg pathVariables: Any): MvcResult =
        mvc.perform(MockMvcRequestBuilders.get(path, *pathVariables)).andReturn()

    private fun performPut(body: Map<String, Any?>): MvcResult =
        mvc.perform(
            MockMvcRequestBuilders.put("/members/me/profile")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jacksonObjectMapper().writeValueAsString(body))
        ).andReturn()

    private fun section(id: Long, name: String) =
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", id, name)

    private fun member(id: Long, fullName: String, phone: String, photoPath: String?) =
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id, photo_url) VALUES (?, ?, ?, false, ?, ?)",
            id, fullName, phone, GROUP_ID, photoPath
        )

    private fun actor(userId: Long, email: String, role: Role, personId: Long?) =
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST(? AS role), true, ?)",
            userId, email, role.name, personId
        )

    private fun authenticateAs(userId: Long, personId: Long?, role: Role) {
        val user = User().apply {
            id = userId
            email = "user-$userId@own.test"
            this.role = role
            if (personId != null) person = Person().apply { id = personId }
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
    }

    private companion object {
        const val GROUP_ID = 993001L
        const val PERSON_SELF = 993101L
        const val PERSON_OTHER = 993102L
        const val USER_SELF = 993201L
        const val USER_OTHER = 993202L
        const val USER_WITHOUT_PERSON = 993203L
    }
}
