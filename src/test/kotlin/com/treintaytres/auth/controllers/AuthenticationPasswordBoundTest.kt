package com.treintaytres.auth.controllers

import com.treintaytres.auth.dtos.requests.LoginUserRequest
import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.services.AuthenticationService
import com.treintaytres.auth.services.JwtService
import com.treintaytres.auth.services.TokenService
import com.treintaytres.user.models.User
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.util.UUID

/**
 * S2: the password carries a declared size at the boundary, 8 to 72 characters (72 is
 * BCrypt's input limit), so an out-of-range value answers 400 with the usual problem
 * detail and never reaches the service, while a value inside the range still does.
 */
class AuthenticationPasswordBoundTest {

    private val jwtService = Mockito.mock(JwtService::class.java)
    private val authenticationService = Mockito.mock(AuthenticationService::class.java)
    private val tokenService = Mockito.mock(TokenService::class.java)

    private val invitationId = UUID.fromString("11a9481e-3c16-4f89-9d06-f80fb0b4df01")
    private val invitation = Token().apply { id = 13L }
    private val user = User().apply { id = 21L }

    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(AuthenticationController(jwtService, authenticationService, tokenService))
        .setControllerAdvice(GlobalExceptionHandler())
        .build()

    private fun passwordOf(length: Int): String = "p".repeat(length)

    private fun login(password: String): MvcResult = mockMvc.perform(
        post("/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"email":"invitee@example.test","password":"$password"}""")
    ).andReturn()

    private fun signup(password: String): MvcResult = mockMvc.perform(
        post("/auth/signup")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"email":"invitee@example.test","password":"$password","username":"Ana",
                 "surnames":"Garcia","invitationToken":"$invitationId","phone":"1234567890",
                 "playedInstrumentTypeIds":[]}
                """.trimIndent()
            )
    ).andReturn()

    private fun loginRequest(password: String) = LoginUserRequest(
        email = "invitee@example.test",
        password = password
    )

    private fun signupRequest(password: String) = RegisterUserRequest(
        email = "invitee@example.test",
        password = password,
        username = "Ana",
        surnames = "Garcia",
        invitationToken = invitationId.toString(),
        phone = "1234567890"
    )

    /**
     * Stubs the whole successful path for one exact password, so the same request arriving at the
     * service is what answers 200: a test with an out-of-range value then sees it accepted.
     */
    private fun stubSuccessfulSignup(password: String) {
        Mockito.`when`(tokenService.validateToken(invitationId)).thenReturn(invitation)
        Mockito.`when`(authenticationService.signUp(signupRequest(password), invitation))
            .thenReturn(user to "raw-refresh-token")
        Mockito.`when`(jwtService.generateToken(user)).thenReturn("signed.access.token")
        Mockito.`when`(jwtService.expirationTime()).thenReturn(3_600_000L)
    }

    private fun stubSuccessfulLogin(password: String) {
        Mockito.`when`(authenticationService.authenticate(loginRequest(password)))
            .thenReturn(user to "raw-refresh-token")
        Mockito.`when`(jwtService.generateToken(user)).thenReturn("signed.access.token")
        Mockito.`when`(jwtService.expirationTime()).thenReturn(3_600_000L)
    }

    private fun assertProblemBadRequest(result: MvcResult, path: String) {
        val body = result.response.contentAsString
        assertEquals(400, result.response.status, "$path answered $body")
        assertEquals(
            MediaType.APPLICATION_PROBLEM_JSON_VALUE,
            result.response.contentType,
            "$path answered $body"
        )
        assertTrue(body.contains("\"status\":400"), "$path answered $body")
        assertTrue(body.contains("\"description\":\"The request is not valid\""), "$path answered $body")
    }

    @Test
    fun `a seven character password is a 400 on signup and on login`() {
        val password = passwordOf(7)
        stubSuccessfulSignup(password)
        stubSuccessfulLogin(password)

        assertProblemBadRequest(signup(password), "/auth/signup")
        assertProblemBadRequest(login(password), "/auth/login")
        Mockito.verify(authenticationService, Mockito.never()).authenticate(loginRequest(password))
    }

    @Test
    fun `a seventy three character password is a 400 on signup and on login`() {
        val password = passwordOf(73)
        stubSuccessfulSignup(password)
        stubSuccessfulLogin(password)

        assertProblemBadRequest(signup(password), "/auth/signup")
        assertProblemBadRequest(login(password), "/auth/login")
        Mockito.verify(authenticationService, Mockito.never()).authenticate(loginRequest(password))
    }

    @Test
    fun `a password inside the range still reaches signup`() {
        for (length in listOf(8, 40, 72)) {
            val password = passwordOf(length)
            stubSuccessfulSignup(password)

            assertEquals(200, signup(password).response.status, "$length characters")
            Mockito.verify(authenticationService).signUp(signupRequest(password), invitation)
        }
    }

    @Test
    fun `a password inside the range still reaches login`() {
        for (length in listOf(8, 40, 72)) {
            val password = passwordOf(length)
            stubSuccessfulLogin(password)

            assertEquals(200, login(password).response.status, "$length characters")
            Mockito.verify(authenticationService).authenticate(loginRequest(password))
        }
    }
}
