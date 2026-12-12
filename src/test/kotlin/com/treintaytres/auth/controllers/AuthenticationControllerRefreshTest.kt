package com.treintaytres.auth.controllers

import com.fasterxml.jackson.databind.ObjectMapper
import com.treintaytres.auth.dtos.requests.RefreshTokenRequest
import com.treintaytres.auth.dtos.responses.AuthResponse
import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.exceptions.TokenExpiredException
import com.treintaytres.auth.services.AuthenticationService
import com.treintaytres.auth.services.JwtService
import com.treintaytres.auth.services.TokenService
import com.treintaytres.user.models.User
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder

class AuthenticationControllerRefreshTest {

    private val jwtService = Mockito.mock(JwtService::class.java)
    private val authenticationService = Mockito.mock(AuthenticationService::class.java)
    private val tokenService = Mockito.mock(TokenService::class.java)
    private val controller = AuthenticationController(jwtService, authenticationService, tokenService)

    @Test
    fun `refresh answers new credentials from the refresh token alone`() {
        val user = User().apply { id = 3L }
        Mockito.`when`(authenticationService.refresh("raw-refresh-token", "", ""))
            .thenReturn(user to "rotated-refresh-token")
        Mockito.`when`(jwtService.generateToken(user)).thenReturn("fresh-access-token")
        Mockito.`when`(jwtService.expirationTime()).thenReturn(3_600_000L)

        val response = controller.refreshToken(RefreshTokenRequest("raw-refresh-token"))

        assertEquals(HttpStatus.OK, response.statusCode)
        assertEquals(AuthResponse("fresh-access-token", 3_600_000L, "rotated-refresh-token"), response.body)
    }

    @Test
    fun `an unknown refresh token answers 401 with a detail and no credentials`() {
        Mockito.doAnswer { throw InvalidTokenException() }
            .`when`(authenticationService).refresh(Mockito.anyString(), Mockito.anyString(), Mockito.anyString())

        val response = controller.refreshToken(RefreshTokenRequest("unknown-refresh-token"))

        assertEquals(HttpStatus.UNAUTHORIZED, response.statusCode)
        assertEquals("The refresh token is not valid", (response.body as ProblemDetail).detail)
    }

    @Test
    fun `an expired refresh token answers 401 with a detail and no credentials`() {
        Mockito.doAnswer { throw TokenExpiredException() }
            .`when`(authenticationService).refresh(Mockito.anyString(), Mockito.anyString(), Mockito.anyString())

        val response = controller.refreshToken(RefreshTokenRequest("stale-refresh-token"))

        assertEquals(HttpStatus.UNAUTHORIZED, response.statusCode)
        assertEquals("The refresh token has expired", (response.body as ProblemDetail).detail)
    }

    @Test
    fun `an empty body answers 401 instead of failing`() {
        Mockito.doAnswer { throw InvalidTokenException() }
            .`when`(authenticationService).refresh(Mockito.anyString(), Mockito.anyString(), Mockito.anyString())

        val response = controller.refreshToken(null)

        assertEquals(HttpStatus.UNAUTHORIZED, response.statusCode)
        assertEquals("The refresh token is not valid", (response.body as ProblemDetail).detail)
    }

    @Test
    fun `a body without the refresh token answers 401`() {
        Mockito.doAnswer { throw InvalidTokenException() }
            .`when`(authenticationService).refresh(Mockito.anyString(), Mockito.anyString(), Mockito.anyString())

        val response = controller.refreshToken(RefreshTokenRequest())

        assertEquals(HttpStatus.UNAUTHORIZED, response.statusCode)
        assertEquals("The refresh token is not valid", (response.body as ProblemDetail).detail)
        Mockito.verify(authenticationService).refresh("", "", "")
    }

    @Test
    fun `an ipAddress longer than the column is rejected before the service`() {
        val tooLongIpAddress = "1".repeat(46)

        assertThrows(InvalidRequestException::class.java) {
            controller.refreshToken(RefreshTokenRequest("raw-refresh-token", "client-agent", tooLongIpAddress))
        }
        Mockito.verify(authenticationService, Mockito.never())
            .refresh(Mockito.anyString(), Mockito.anyString(), Mockito.anyString())
    }

    @Test
    fun `userAgent and ipAddress reach the service trimmed`() {
        val user = User().apply { id = 4L }
        Mockito.`when`(authenticationService.refresh("raw-refresh-token", "client-agent", "10.0.0.8"))
            .thenReturn(user to "rotated-refresh-token")
        Mockito.`when`(jwtService.generateToken(user)).thenReturn("fresh-access-token")
        Mockito.`when`(jwtService.expirationTime()).thenReturn(3_600_000L)

        val response = controller.refreshToken(
            RefreshTokenRequest("raw-refresh-token", "  client-agent  ", " 10.0.0.8 ")
        )

        assertEquals(HttpStatus.OK, response.statusCode)
        Mockito.verify(authenticationService).refresh("raw-refresh-token", "client-agent", "10.0.0.8")
    }

    @Test
    fun `a blank ipAddress reaches the service as an empty string`() {
        val user = User().apply { id = 5L }
        Mockito.`when`(authenticationService.refresh("raw-refresh-token", "", ""))
            .thenReturn(user to "rotated-refresh-token")
        Mockito.`when`(jwtService.generateToken(user)).thenReturn("fresh-access-token")
        Mockito.`when`(jwtService.expirationTime()).thenReturn(3_600_000L)

        controller.refreshToken(RefreshTokenRequest("raw-refresh-token", "   ", "   "))

        Mockito.verify(authenticationService).refresh("raw-refresh-token", "", "")
    }

    @Test
    fun `a body that still carries the access token is accepted`() {
        val mapper: ObjectMapper = Jackson2ObjectMapperBuilder.json().build()

        val request = mapper.readValue(
            """{"token":"stale.access.token","refreshToken":"raw-refresh-token"}""",
            RefreshTokenRequest::class.java
        )

        assertEquals("raw-refresh-token", request.refreshToken)
        assertNull(request.userAgent)
        assertNull(request.ipAddress)
    }
}
