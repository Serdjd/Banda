package com.treintaytres.auth.exceptions

import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.access.AccessDeniedHandler

/**
 * Anonymous requests and request-level denials are answered inside the security filter
 * chain, so they never reach [GlobalExceptionHandler]. Both write the same stable
 * `application/problem+json` body as the advice, so a client can always read `detail`.
 */
object ApiAuthenticationEntryPoint : AuthenticationEntryPoint {

    override fun commence(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authException: AuthenticationException
    ) {
        writeSecurityError(
            request = request,
            response = response,
            status = HttpStatus.UNAUTHORIZED,
            detail = "Authentication is required",
            description = "The request carries no valid access token",
            headers = mapOf("WWW-Authenticate" to "Bearer")
        )
    }
}

class ApiAccessDeniedHandler : AccessDeniedHandler {

    override fun handle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        accessDeniedException: AccessDeniedException
    ) {
        writeSecurityError(
            request = request,
            response = response,
            status = HttpStatus.FORBIDDEN,
            detail = accessDeniedException.message ?: "Access Denied",
            description = "You are not allowed to access this resource"
        )
    }
}

private val securityErrorMapper = ObjectMapper()

private fun writeSecurityError(
    request: HttpServletRequest,
    response: HttpServletResponse,
    status: HttpStatus,
    detail: String,
    description: String,
    headers: Map<String, String> = emptyMap()
) {
    response.status = status.value()
    response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
    headers.forEach { (name, value) -> response.setHeader(name, value) }

    // An explicit map keeps the body flat and identical to the advice's ProblemDetail,
    // without depending on a shared ObjectMapper bean inside the security chain.
    securityErrorMapper.writeValue(
        response.writer,
        linkedMapOf(
            "type" to "about:blank",
            "title" to status.reasonPhrase,
            "status" to status.value(),
            "detail" to detail,
            "instance" to request.requestURI,
            "description" to description
        )
    )
}
