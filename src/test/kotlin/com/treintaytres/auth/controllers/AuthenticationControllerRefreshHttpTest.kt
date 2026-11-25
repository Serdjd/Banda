package com.treintaytres.auth.controllers

import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.services.AuthenticationService
import com.treintaytres.auth.services.JwtService
import com.treintaytres.auth.services.TokenService
import com.treintaytres.user.models.User
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders

/** Wire-level behaviour of `POST /auth/refresh`: what a client can actually send. */
class AuthenticationControllerRefreshHttpTest {

    private val jwtService = Mockito.mock(JwtService::class.java)
    private val authenticationService = Mockito.mock(AuthenticationService::class.java)
    private val tokenService = Mockito.mock(TokenService::class.java)

    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(AuthenticationController(jwtService, authenticationService, tokenService))
        .setControllerAdvice(GlobalExceptionHandler())
        .build()

    private fun rejectAnyCredential() {
        Mockito.doAnswer { throw InvalidTokenException() }
            .`when`(authenticationService).refresh(anyString(), anyString(), anyString())
    }

    @Test
    fun `an empty body answers 401 and not a server error`() {
        rejectAnyCredential()

        mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `an empty json object answers 401`() {
        rejectAnyCredential()

        mockMvc.perform(
            post("/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{}")
        ).andExpect(status().isUnauthorized)
    }

    @Test
    fun `a body sent with an unsupported content type answers 4xx and not a server error`() {
        mockMvc.perform(
            post("/auth/refresh").contentType(MediaType.TEXT_PLAIN).content("refreshToken=raw")
        ).andExpect(status().is4xxClientError)
    }

    @Test
    fun `a broken json body answers 400`() {
        mockMvc.perform(
            post("/auth/refresh").contentType(MediaType.APPLICATION_JSON).content("{not json")
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `an ipAddress longer than the column answers 400`() {
        mockMvc.perform(
            post("/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"refreshToken":"raw-refresh-token","ipAddress":"${"1".repeat(46)}"}""")
        ).andExpect(status().isBadRequest)

        Mockito.verify(authenticationService, Mockito.never())
            .refresh(anyString(), anyString(), anyString())
    }

    @Test
    fun `a valid refresh token answers new credentials`() {
        val user = User().apply { id = 6L }
        Mockito.`when`(authenticationService.refresh("raw-refresh-token", "", ""))
            .thenReturn(user to "rotated-refresh-token")
        Mockito.`when`(jwtService.generateToken(user)).thenReturn("fresh-access-token")
        Mockito.`when`(jwtService.expirationTime()).thenReturn(3_600_000L)

        mockMvc.perform(
            post("/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"refreshToken":"raw-refresh-token"}""")
        ).andExpect(status().isOk)
            .andExpect(jsonPath("$.token").value("fresh-access-token"))
            .andExpect(jsonPath("$.refreshToken").value("rotated-refresh-token"))
            .andExpect(jsonPath("$.tokenExpiresIn").value(3_600_000))
    }
}
