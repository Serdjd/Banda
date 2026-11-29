package com.treintaytres.auth.controllers

import com.treintaytres.auth.dtos.requests.LoginUserRequest
import com.treintaytres.auth.dtos.requests.RefreshTokenRequest
import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.auth.dtos.responses.AuthResponse
import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.exceptions.TokenAlreadyUsedException
import com.treintaytres.auth.exceptions.TokenExpiredException
import com.treintaytres.auth.models.RefreshToken
import com.treintaytres.auth.services.AuthenticationService
import com.treintaytres.auth.services.JwtService
import com.treintaytres.auth.services.TokenService
import com.treintaytres.user.models.User
import io.swagger.v3.oas.annotations.security.SecurityRequirements
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RequestMapping("/auth")
@RestController
@SecurityRequirements
class AuthenticationController(
    private val jwtService: JwtService,
    private val authenticationService: AuthenticationService,
    private val tokenService: TokenService
) {

    @PostMapping("/signup")
    fun register(@RequestBody registerUserRequest: RegisterUserRequest): ResponseEntity<AuthResponse> {
        return try {
            val token = UUID.fromString(registerUserRequest.invitationToken)
            val invitation = tokenService.validateToken(token)
            val (user, refreshToken) = authenticationService.signUp(registerUserRequest, invitation)
            val authResponse = AuthResponse(
                jwtService.generateToken(user),
                jwtService.expirationTime(),
                refreshToken
            )

            ResponseEntity(authResponse, HttpStatus.OK)
        } catch (_: IllegalArgumentException) {
            ResponseEntity.badRequest().build()
        } catch (_: InvalidTokenException) {
            ResponseEntity.badRequest().build()
        } catch (_: TokenExpiredException) {
            ResponseEntity.badRequest().build()
        } catch (_: TokenAlreadyUsedException) {
            ResponseEntity.badRequest().build()
        }
    }

    @PostMapping("/login")
    fun authenticate(@RequestBody loginUserRequest: LoginUserRequest): ResponseEntity<AuthResponse> {
        val (authenticatedUser, token) = authenticationService.authenticate(loginUserRequest)

        val jwtToken: String = jwtService.generateToken(authenticatedUser)
        val authResponse = AuthResponse(
            jwtToken,
            jwtService.expirationTime(),
            token
        )

        return ResponseEntity(authResponse, HttpStatus.OK)
    }

    @PostMapping("/refresh", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun refreshToken(
        @RequestBody(required = false) refreshTokenRequest: RefreshTokenRequest?,
    ): ResponseEntity<AuthResponse> {
        val userAgent = refreshTokenRequest?.userAgent?.trim().orEmpty()
        val ipAddress = refreshTokenRequest?.ipAddress?.trim().orEmpty()
        if (ipAddress.length > RefreshToken.IP_ADDRESS_MAX_LENGTH) {
            throw InvalidRequestException(
                "ipAddress must not exceed ${RefreshToken.IP_ADDRESS_MAX_LENGTH} characters"
            )
        }

        return try {
            val (user, token) = authenticationService.refresh(
                refreshTokenRequest?.refreshToken.orEmpty(),
                userAgent,
                ipAddress,
            )
            val jwtToken: String = jwtService.generateToken(user)
            val response = AuthResponse(
                jwtToken,
                jwtService.expirationTime(),
                token
            )

            ResponseEntity(response, HttpStatus.OK)
        } catch (_: InvalidTokenException) {
            ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
        } catch (_: TokenExpiredException) {
            ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
        }
    }

}
