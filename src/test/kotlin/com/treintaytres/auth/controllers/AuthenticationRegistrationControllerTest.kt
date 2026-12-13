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
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity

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

    @Test
    fun `an email another account already uses answers 400 naming that address`() {
        val response = registerFailingOn(
            DataIntegrityViolationException(
                "could not execute statement [ERROR: duplicate key value violates unique constraint " +
                    "\"users_email\" Detail: Key (email)=(invitee@example.test) already exists.]"
            )
        )

        assertEquals(HttpStatus.BAD_REQUEST, response.statusCode)
        assertEquals(
            "An account with email invitee@example.test already exists",
            (response.body as ProblemDetail).detail
        )
    }

    @Test
    fun `a member who already has an account answers 400 naming the phone`() {
        val response = registerFailingOn(
            DataIntegrityViolationException(
                "could not execute statement [ERROR: duplicate key value violates unique constraint " +
                    "\"person_unique\" Detail: Key (person_id)=(77) already exists.]"
            )
        )

        assertEquals(HttpStatus.BAD_REQUEST, response.statusCode)
        assertEquals(
            "The member registered with phone 1234567890 already has an account",
            (response.body as ProblemDetail).detail
        )
    }

    @Test
    fun `the two constraints answer different details`() {
        val byEmail = registerFailingOn(
            DataIntegrityViolationException("duplicate key value violates unique constraint \"users_email\"")
        )
        val byMember = registerFailingOn(
            DataIntegrityViolationException("duplicate key value violates unique constraint \"person_unique\"")
        )

        val emailDetail = (byEmail.body as ProblemDetail).detail
        val memberDetail = (byMember.body as ProblemDetail).detail
        org.junit.jupiter.api.Assertions.assertNotEquals(emailDetail, memberDetail)
    }

    @Test
    fun `any other integrity failure is rethrown so it stays a server error`() {
        val failure = DataIntegrityViolationException(
            "duplicate key value violates unique constraint \"uuid\""
        )

        val thrown = assertThrows(DataIntegrityViolationException::class.java) {
            registerFailingOn(failure)
        }

        org.junit.jupiter.api.Assertions.assertSame(failure, thrown)
    }

    private fun registerFailingOn(failure: DataIntegrityViolationException): ResponseEntity<*> {
        val authenticationService = Mockito.mock(AuthenticationService::class.java)
        val tokenService = Mockito.mock(TokenService::class.java)
        val invitationId = UUID.fromString("11a9481e-3c16-4f89-9d06-f80fb0b4df01")
        val invitation = Token().apply { id = 13L }
        val request = RegisterUserRequest(
            email = "invitee@example.test",
            password = "plain-password",
            username = "Ana",
            surnames = "García",
            invitationToken = invitationId.toString(),
            phone = "1234567890"
        )
        Mockito.`when`(tokenService.validateToken(invitationId)).thenReturn(invitation)
        Mockito.`when`(authenticationService.signUp(request, invitation)).thenAnswer { throw failure }

        return AuthenticationController(
            Mockito.mock(JwtService::class.java),
            authenticationService,
            tokenService
        ).register(request)
    }
}
