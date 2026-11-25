package com.treintaytres.auth.exceptions

import com.treintaytres.auth.controllers.AuthenticationController
import com.treintaytres.auth.services.AuthenticationService
import com.treintaytres.auth.services.JwtService
import com.treintaytres.auth.services.TokenService
import com.treintaytres.user.models.User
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

/** S6: an `Accept` the API cannot satisfy answers 406, never 500, and must not rotate a token. */
class AcceptNegotiationContractTest {

    private val user = User().apply { id = 6L }

    private fun mockMvc(): Pair<MockMvc, AuthenticationService> {
        val authenticationService = Mockito.mock(AuthenticationService::class.java)
        Mockito.`when`(authenticationService.refresh(anyString(), anyString(), anyString()))
            .thenReturn(user to "rotated-refresh-token")
        val jwtService = Mockito.mock(JwtService::class.java)
        Mockito.`when`(jwtService.generateToken(user)).thenReturn("fresh-access-token")
        Mockito.`when`(jwtService.expirationTime()).thenReturn(3_600_000L)
        val mockMvc = MockMvcBuilders
            .standaloneSetup(
                AuthenticationController(jwtService, authenticationService, Mockito.mock(TokenService::class.java))
            )
            .setControllerAdvice(GlobalExceptionHandler())
            .build()
        return mockMvc to authenticationService
    }

    private fun refresh(mockMvc: MockMvc, accept: String): MvcResult = mockMvc.perform(
        post("/auth/refresh")
            .contentType(MediaType.APPLICATION_JSON)
            .content("""{"refreshToken":"raw-refresh-token"}""")
            .header("Accept", accept)
    ).andReturn()

    @Test
    fun `an unacceptable Accept answers 406 with problem json and rotates nothing`() {
        for (accept in listOf("text/html", "text/plain", "application/xml")) {
            val (mockMvc, authenticationService) = mockMvc()

            val result = refresh(mockMvc, accept)

            assertEquals(406, result.response.status, "Accept: $accept")
            assertEquals("application/problem+json", result.response.contentType)
            assertTrue(
                result.response.contentAsString
                    .contains("\"description\":\"The requested representation is not available\""),
                "body was " + result.response.contentAsString
            )
            Mockito.verify(authenticationService, Mockito.never())
                .refresh(anyString(), anyString(), anyString())
        }
    }

    @Test
    fun `a satisfiable Accept keeps the success response`() {
        for (accept in listOf(
            "application/json",
            "*/*",
            "text/html,application/json;q=0.9,*/*;q=0.8"
        )) {
            val (mockMvc, _) = mockMvc()

            val result = refresh(mockMvc, accept)

            assertEquals(200, result.response.status, "Accept: $accept")
            assertEquals("application/json", result.response.contentType)
            assertTrue(
                result.response.contentAsString.contains("\"refreshToken\":\"rotated-refresh-token\""),
                "body was " + result.response.contentAsString
            )
        }
    }
}
