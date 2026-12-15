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
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirements
import jakarta.validation.Valid
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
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

    /**
     * S4: every failure answers `application/problem+json` with a `detail` that names the case,
     * so the client can tell a malformed token from an unknown, an expired or an already used
     * one, and a blank phone from an instrument type it cannot resolve — all of them 400, as the
     * contract declares. The success content is pinned because the wildcard return type would
     * otherwise document the body as an unnamed object.
     *
     * S8: the two constraints a registration can violate are also 400 with their own `detail`, and
     * any other integrity failure is rethrown to stay the 500 nobody declared.
     */
    @PostMapping("/signup")
    @ApiResponse(
        responseCode = "200",
        description = "The invitation is consumed and the new credentials are returned",
        content = [
            Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = Schema(implementation = AuthResponse::class)
            )
        ]
    )
    fun register(@Valid @RequestBody registerUserRequest: RegisterUserRequest): ResponseEntity<*> {
        // The token is parsed first, in its own branch: `UUID.fromString` also throws
        // `IllegalArgumentException`, and folding it into the payload branch would have hidden a
        // malformed token behind the phone message.
        val token = try {
            UUID.fromString(registerUserRequest.invitationToken)
        } catch (_: IllegalArgumentException) {
            return signupProblem(MALFORMED_INVITATION_TOKEN)
        }

        return try {
            val invitation = tokenService.validateToken(token)
            val (user, refreshToken) = authenticationService.signUp(registerUserRequest, invitation)
            val authResponse = AuthResponse(
                jwtService.generateToken(user),
                jwtService.expirationTime(),
                refreshToken
            )

            ResponseEntity(authResponse, HttpStatus.OK)
        } catch (_: InvalidTokenException) {
            signupProblem(UNKNOWN_INVITATION_TOKEN)
        } catch (_: TokenExpiredException) {
            signupProblem(EXPIRED_INVITATION_TOKEN)
        } catch (_: TokenAlreadyUsedException) {
            signupProblem(USED_INVITATION_TOKEN)
        } catch (invalidPayload: IllegalArgumentException) {
            // The service states the field in its own message, and that message is the detail the
            // client shows: "Phone is required for registration" is not the same case as an
            // unresolvable played-instrument type.
            signupProblem(
                invalidPayload.message?.takeIf(String::isNotBlank) ?: INVALID_SIGNUP_PAYLOAD
            )
        } catch (integrityFailure: DataIntegrityViolationException) {
            integrityProblem(integrityFailure, registerUserRequest)
        }
    }

    @PostMapping("/login")
    fun authenticate(@Valid @RequestBody loginUserRequest: LoginUserRequest): ResponseEntity<AuthResponse> {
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
    @ApiResponse(
        responseCode = "200",
        description = "The refresh token is rotated and new credentials are returned",
        content = [
            Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = Schema(implementation = AuthResponse::class)
            )
        ]
    )
    fun refreshToken(
        @RequestBody(required = false) refreshTokenRequest: RefreshTokenRequest?,
    ): ResponseEntity<*> {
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
            refreshProblem(INVALID_REFRESH_TOKEN)
        } catch (_: TokenExpiredException) {
            refreshProblem(EXPIRED_REFRESH_TOKEN)
        }
    }

    private fun signupProblem(detail: String): ResponseEntity<ProblemDetail> =
        problem(HttpStatus.BAD_REQUEST, SIGNUP_DESCRIPTION, detail)

    private fun refreshProblem(detail: String): ResponseEntity<ProblemDetail> =
        problem(HttpStatus.UNAUTHORIZED, REFRESH_DESCRIPTION, detail)

    /**
     * S8: the two unique constraints a registration can violate are ordinary answers.
     *
     * Observed live: an invitation for an address that already has an account answered 500 with
     * `duplicate key value violates unique constraint "users_email"`, and two registrations for
     * the same member would race into `person_unique` the same way. Both are invalid input with a
     * `detail` the client can show, so the same request twice now always gets the same clear
     * answer. Any other integrity failure is rethrown here, so it still reaches the advice as the
     * 500 nobody declared.
     */
    private fun integrityProblem(
        failure: DataIntegrityViolationException,
        request: RegisterUserRequest
    ): ResponseEntity<ProblemDetail> = when (constraintNameOf(failure)) {
        PERSON_UNIQUE -> signupProblem(
            "The member registered with phone ${request.phone.trim()} already has an account"
        )
        USERS_EMAIL -> signupProblem(
            "An account with email ${request.email.trim()} already exists"
        )
        else -> throw failure
    }

    /**
     * The constraint the database refused, read from the message the driver produced: Hibernate
     * states `duplicate key value violates unique constraint "users_email"` at the level that
     * failed, and the whole cause chain is searched because a failure raised at commit wraps it
     * twice. The name is the only part of that message this class uses.
     */
    private fun constraintNameOf(failure: Throwable): String? {
        val messages = StringBuilder()
        var current: Throwable? = failure
        while (current != null) {
            current.message?.let { messages.append(it).append(' ') }
            current = current.cause
        }
        val reported = messages.toString()
        return KNOWN_CONSTRAINTS.firstOrNull { reported.contains(it) }
    }

    private fun problem(
        status: HttpStatus,
        description: String,
        detail: String
    ): ResponseEntity<ProblemDetail> {
        val problem = ProblemDetail.forStatusAndDetail(status, detail)
        problem.setProperty("description", description)
        return ResponseEntity.status(status)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem)
    }

    private companion object {
        const val MALFORMED_INVITATION_TOKEN = "The invitation token is malformed"
        const val UNKNOWN_INVITATION_TOKEN = "The invitation token is not valid"
        const val EXPIRED_INVITATION_TOKEN = "The invitation token has expired"
        const val USED_INVITATION_TOKEN = "The invitation token has already been used"
        const val INVALID_SIGNUP_PAYLOAD = "The signup request is not valid"
        const val INVALID_REFRESH_TOKEN = "The refresh token is not valid"
        const val EXPIRED_REFRESH_TOKEN = "The refresh token has expired"

        // Same descriptions the advice uses for these two families; `detail` names the case.
        const val SIGNUP_DESCRIPTION = "The request is not valid"
        const val REFRESH_DESCRIPTION = "The request carries no valid refresh token"

        // The two constraints of `public."user"` a registration can violate (S8).
        const val PERSON_UNIQUE = "person_unique"
        const val USERS_EMAIL = "users_email"
        val KNOWN_CONSTRAINTS = listOf(PERSON_UNIQUE, USERS_EMAIL)
    }
}
