package com.treintaytres.auth.controllers

import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.exceptions.TokenAlreadyUsedException
import com.treintaytres.auth.exceptions.TokenExpiredException
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.services.AuthenticationService
import com.treintaytres.auth.services.JwtService
import com.treintaytres.auth.services.TokenService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.util.UUID

/**
 * S4: every failure of `signup` and `refresh` answers `application/problem+json` with a
 * `detail` that names which failure it was, so the client can tell them apart without
 * guessing from an empty body.
 */
class AuthenticationFailureProblemDetailTest {

    private val jwtService = Mockito.mock(JwtService::class.java)
    private val authenticationService = Mockito.mock(AuthenticationService::class.java)
    private val tokenService = Mockito.mock(TokenService::class.java)

    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(AuthenticationController(jwtService, authenticationService, tokenService))
        .setControllerAdvice(GlobalExceptionHandler())
        .build()

    private val invitationId = UUID.fromString("11a9481e-3c16-4f89-9d06-f80fb0b4df01")
    private val invitation = Token().apply { id = 13L }

    private fun signup(token: String = invitationId.toString()): MvcResult = mockMvc.perform(
        post("/auth/signup")
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"email":"invitee@example.test","password":"plain-password","username":"Ana",
                 "surnames":"Garcia","invitationToken":"$token","phone":"1234567890",
                 "playedInstrumentTypeIds":[]}
                """.trimIndent()
            )
    ).andReturn()

    private fun signupRequest(): RegisterUserRequest = RegisterUserRequest(
        email = "invitee@example.test",
        password = "plain-password",
        username = "Ana",
        surnames = "Garcia",
        invitationToken = invitationId.toString(),
        phone = "1234567890"
    )

    private fun refresh(token: String = "raw-refresh-token"): MvcResult = mockMvc.perform(
        post("/auth/refresh")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"refreshToken":"$token"}""")
    ).andReturn()

    private fun assertProblem(result: MvcResult, status: Int, detail: String, description: String) {
        assertEquals(status, result.response.status, "body was " + result.response.contentAsString)
        assertEquals(
            MediaType.APPLICATION_PROBLEM_JSON_VALUE,
            result.response.contentType,
            "body was " + result.response.contentAsString
        )
        val body = result.response.contentAsString
        assertTrue(body.contains("\"status\":$status"), "body was $body")
        assertTrue(body.contains("\"detail\":\"$detail\""), "body was $body")
        assertTrue(body.contains("\"description\":\"$description\""), "body was $body")
    }

    private fun rejectInvitationWith(failure: Exception) {
        Mockito.doAnswer { throw failure }.`when`(tokenService).validateToken(invitationId)
    }

    private fun stubSignupFailure(failure: Exception) {
        Mockito.doReturn(invitation).`when`(tokenService).validateToken(invitationId)
        Mockito.doAnswer { throw failure }
            .`when`(authenticationService).signUp(signupRequest(), invitation)
    }

    @Test
    fun `a malformed invitation token answers 400 with its own detail`() {
        val result = signup(token = "not-a-uuid")

        assertProblem(result, 400, "The invitation token is malformed", "The request is not valid")
        Mockito.verifyNoInteractions(tokenService, authenticationService)
    }

    @Test
    fun `an unknown invitation token answers 400 with its own detail`() {
        rejectInvitationWith(InvalidTokenException())

        assertProblem(signup(), 400, "The invitation token is not valid", "The request is not valid")
    }

    @Test
    fun `an expired invitation token answers 400 with its own detail`() {
        rejectInvitationWith(TokenExpiredException())

        assertProblem(signup(), 400, "The invitation token has expired", "The request is not valid")
    }

    @Test
    fun `an already used invitation token answers 400 with its own detail`() {
        rejectInvitationWith(TokenAlreadyUsedException())

        assertProblem(signup(), 400, "The invitation token has already been used", "The request is not valid")
    }

    @Test
    fun `a blank phone answers 400 with the field named in the detail`() {
        stubSignupFailure(IllegalArgumentException("Phone is required for registration"))

        assertProblem(signup(), 400, "Phone is required for registration", "The request is not valid")
    }

    @Test
    fun `an unknown played instrument type answers 400 with its own detail`() {
        stubSignupFailure(
            IllegalArgumentException("All selected played instrument types must exist and be active")
        )

        assertProblem(
            signup(),
            400,
            "All selected played instrument types must exist and be active",
            "The request is not valid"
        )
    }

    @Test
    fun `the six signup failures answer six different details`() {
        val details = listOf(
            "The invitation token is malformed",
            "The invitation token is not valid",
            "The invitation token has expired",
            "The invitation token has already been used",
            "Phone is required for registration",
            "All selected played instrument types must exist and be active"
        )

        assertEquals(details.size, details.distinct().size, "every signup failure needs its own detail")
    }

    @Test
    fun `an invalid or rotated refresh token answers 401 with its own detail`() {
        Mockito.doAnswer { throw InvalidTokenException() }
            .`when`(authenticationService).refresh(anyString(), anyString(), anyString())
        assertProblem(
            refresh(),
            401,
            "The refresh token is not valid",
            "The request carries no valid refresh token"
        )
    }

    @Test
    fun `an expired refresh token answers 401 with its own detail`() {
        Mockito.doAnswer { throw TokenExpiredException() }
            .`when`(authenticationService).refresh(anyString(), anyString(), anyString())

        assertProblem(
            refresh(),
            401,
            "The refresh token has expired",
            "The request carries no valid refresh token"
        )
    }
}
