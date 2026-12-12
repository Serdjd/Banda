package com.treintaytres.auth.controllers

import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.auth.dtos.responses.AuthResponse
import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.services.AuthenticationService
import com.treintaytres.auth.services.JwtService
import com.treintaytres.auth.services.TokenService
import com.treintaytres.user.models.User
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.http.HttpStatus

class AuthenticationRegistrationControllerTest {
    @Test
    fun `a valid invitation still answers 200 with the issued credentials`() {
        val jwtService = Mockito.mock(JwtService::class.java)
        val authenticationService = Mockito.mock(AuthenticationService::class.java)
        val tokenService = Mockito.mock(TokenService::class.java)
        val invitationId = UUID.fromString("11a9481e-3c16-4f89-9d06-f80fb0b4df01")
        val invitation = Token().apply { id = 13L }
        val user = User().apply { id = 21L }
        val request = RegisterUserRequest(
            email = "invitee@example.test",
            password = "plain-password",
            username = "Ana",
            surnames = "García",
            invitationToken = invitationId.toString(),
            phone = "1234567890"
        )
        Mockito.`when`(tokenService.validateToken(invitationId)).thenReturn(invitation)
        Mockito.`when`(authenticationService.signUp(request, invitation)).thenReturn(user to "raw-refresh-token")
        Mockito.`when`(jwtService.generateToken(user)).thenReturn("signed.access.token")
        Mockito.`when`(jwtService.expirationTime()).thenReturn(3_600_000L)

        val response = AuthenticationController(jwtService, authenticationService, tokenService).register(request)

        assertEquals(HttpStatus.OK, response.statusCode)
        assertEquals(AuthResponse("signed.access.token", 3_600_000L, "raw-refresh-token"), response.body)
    }

    @Test
    fun `invalid invitation email is returned as bad request`() {
        val jwtService = Mockito.mock(JwtService::class.java)
        val authenticationService = Mockito.mock(AuthenticationService::class.java)
        val tokenService = Mockito.mock(TokenService::class.java)
        val invitation = Token().apply { id = 13L }
        val invitationId = UUID.fromString("11a9481e-3c16-4f89-9d06-f80fb0b4df01")
        Mockito.`when`(tokenService.validateToken(invitationId)).thenReturn(invitation)
        val request = RegisterUserRequest(
            email = "different@example.test",
            password = "plain-password",
            username = "Ana",
            surnames = "García",
            invitationToken = invitationId.toString(),
            phone = "1234567890"
        )
        Mockito.`when`(authenticationService.signUp(request, invitation))
            .thenAnswer { throw InvalidTokenException() }
        val controller = AuthenticationController(jwtService, authenticationService, tokenService)

        val response = controller.register(request)

        assertEquals(HttpStatus.BAD_REQUEST, response.statusCode)
        Mockito.verifyNoInteractions(jwtService)
    }

    @Test
    fun `malformed invitation token is returned as bad request`() {
        val controller = AuthenticationController(
            Mockito.mock(JwtService::class.java),
            Mockito.mock(AuthenticationService::class.java),
            Mockito.mock(TokenService::class.java)
        )

        val response = controller.register(
            RegisterUserRequest("invitee@example.test", "plain-password", "Ana", "García", "not-a-uuid", "1234567890")
        )

        assertEquals(HttpStatus.BAD_REQUEST, response.statusCode)
    }
}
