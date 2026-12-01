package com.treintaytres.auth.exceptions

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.InsufficientAuthenticationException
import kotlin.test.assertEquals

/**
 * Filter-level failures never reach the MVC advice. They must still answer with the same
 * stable problem body, and an anonymous request must be a 401 challenge, not a bare 403.
 */
class SecurityErrorHandlerContractTest {

    private val objectMapper = jacksonObjectMapper().findAndRegisterModules()

    @Test
    fun `an anonymous request is answered 401 with a bearer challenge and a problem body`() {
        val response = MockHttpServletResponse()

        ApiAuthenticationEntryPoint.commence(
            MockHttpServletRequest(),
            response,
            InsufficientAuthenticationException("no token")
        )

        val body = objectMapper.readTree(response.contentAsString)
        assertEquals(401, response.status)
        assertEquals("Bearer", response.getHeader("WWW-Authenticate"))
        assertEquals(true, response.contentType?.startsWith("application/problem+json"))
        assertEquals(401, body["status"].asInt())
        assertEquals("Authentication is required", body["detail"].asText())
    }

    @Test
    fun `a request-level denial is answered 403 with a problem body`() {
        val response = MockHttpServletResponse()

        ApiAccessDeniedHandler().handle(
            MockHttpServletRequest(),
            response,
            AccessDeniedException("Access Denied")
        )

        val body = objectMapper.readTree(response.contentAsString)
        assertEquals(403, response.status)
        assertEquals(true, response.contentType?.startsWith("application/problem+json"))
        assertEquals(403, body["status"].asInt())
        assertEquals("Access Denied", body["detail"].asText())
    }
}
