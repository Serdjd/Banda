package com.treintaytres.auth.controllers

import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.auth.services.AuthenticationService
import com.treintaytres.auth.services.JwtService
import com.treintaytres.auth.services.TokenService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/** S6: an empty or unreadable body on login and signup answers 400, never 500. */
class AuthenticationControllerEmptyBodyTest {

    private fun mockMvc(): MockMvc = MockMvcBuilders
        .standaloneSetup(
            AuthenticationController(
                Mockito.mock(JwtService::class.java),
                Mockito.mock(AuthenticationService::class.java),
                Mockito.mock(TokenService::class.java),
            )
        )
        .setControllerAdvice(GlobalExceptionHandler())
        .build()

    @Test
    fun `an empty body on login and signup answers 400`() {
        for (path in listOf("/auth/login", "/auth/signup")) {
            assertEquals(
                400,
                mockMvc().perform(post(path).contentType(MediaType.APPLICATION_JSON)).andReturn().response.status,
                "no body on $path"
            )
            assertEquals(
                400,
                mockMvc().perform(post(path).contentType(MediaType.APPLICATION_JSON).content(""))
                    .andReturn().response.status,
                "empty string on $path"
            )
        }
    }
}
