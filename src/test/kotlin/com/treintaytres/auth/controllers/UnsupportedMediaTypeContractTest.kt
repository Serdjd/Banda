package com.treintaytres.auth.controllers

import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.auth.services.AuthenticationService
import com.treintaytres.auth.services.JwtService
import com.treintaytres.auth.services.TokenService
import com.treintaytres.user.controllers.GroupController
import com.treintaytres.user.services.GroupManagementService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/** A body the server cannot read is a client error (415), never a server error. */
class UnsupportedMediaTypeContractTest {

    private fun authMvc(): MockMvc = MockMvcBuilders
        .standaloneSetup(
            AuthenticationController(
                Mockito.mock(JwtService::class.java),
                Mockito.mock(AuthenticationService::class.java),
                Mockito.mock(TokenService::class.java),
            )
        )
        .setControllerAdvice(GlobalExceptionHandler())
        .build()

    private fun assertUnsupportedMediaType(result: MvcResult) {
        assertEquals(415, result.response.status, "body was " + result.response.contentAsString)
        assertEquals("application/problem+json", result.response.contentType)
        assertTrue(
            result.response.contentAsString.contains("\"description\":\"The content type is not supported\""),
            "body was " + result.response.contentAsString
        )
    }

    @Test
    fun `a text plain body on the refresh endpoint answers 415`() {
        assertUnsupportedMediaType(
            authMvc().perform(
                post("/auth/refresh").contentType(MediaType.TEXT_PLAIN).content("refreshToken=raw")
            ).andReturn()
        )
    }

    @Test
    fun `an xml body and a body without a content type answer 415`() {
        assertUnsupportedMediaType(
            authMvc().perform(
                post("/auth/refresh").contentType(MediaType.APPLICATION_XML).content("<refreshToken>raw</refreshToken>")
            ).andReturn()
        )
        assertUnsupportedMediaType(
            authMvc().perform(post("/auth/refresh").content("""{"refreshToken":"raw"}""")).andReturn()
        )
    }

    @Test
    fun `an unsupported content type outside auth answers 415 too`() {
        val mockMvc = MockMvcBuilders
            .standaloneSetup(GroupController(Mockito.mock(GroupManagementService::class.java)))
            .setControllerAdvice(GlobalExceptionHandler())
            .build()

        assertUnsupportedMediaType(
            mockMvc.perform(post("/groups").contentType(MediaType.TEXT_PLAIN).content("name=sheet")).andReturn()
        )
    }
}
