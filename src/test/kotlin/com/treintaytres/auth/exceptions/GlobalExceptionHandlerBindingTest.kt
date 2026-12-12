package com.treintaytres.auth.exceptions

import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.security.authorization.AuthorizationDecision
import org.springframework.security.authorization.AuthorizationDeniedException
import kotlin.test.assertEquals

/**
 * Pins the exception type each branch is bound to. The advice once named
 * `AccessDeniedException` without importing it, so Kotlin resolved the default-imported
 * `kotlin.io` type and every denial of `@PreAuthorize` fell to the catch-all as a 500.
 */
class GlobalExceptionHandlerBindingTest {

    private val advice = GlobalExceptionHandler()

    @Test
    fun `a spring security denial answers forbidden`() {
        val problem = advice.handleException(
            AuthorizationDeniedException("Access Denied", AuthorizationDecision(false))
        )

        assertEquals(HttpStatus.FORBIDDEN.value(), problem.status)
        assertEquals("Access Denied", problem.detail)
    }

    @Test
    fun `a spring access denied exception answers forbidden`() {
        val problem = advice.handleException(
            org.springframework.security.access.AccessDeniedException("Access Denied")
        )

        assertEquals(HttpStatus.FORBIDDEN.value(), problem.status)
    }

    @Test
    fun `the kotlin io type of the same name is not the security branch`() {
        val problem = advice.handleException(
            kotlin.io.AccessDeniedException(java.io.File("item.txt"), null, "denied")
        )

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), problem.status)
    }

    // S1: `require(...)` throws IllegalArgumentException, which is the dominant validation
    // convention in this repository, so it answers invalid input instead of a server fault.
    @Test
    fun `a require failure answers bad request with its own message`() {
        val problem = advice.handleException(
            IllegalArgumentException("Instrument name must not be blank")
        )

        assertEquals(HttpStatus.BAD_REQUEST.value(), problem.status)
        assertEquals("Instrument name must not be blank", problem.detail)
        assertEquals("The request is not valid", problem.properties?.get("description"))
    }

    @Test
    fun `an unexpected failure never echoes its message`() {
        val problem = advice.handleException(
            IllegalStateException("jdbc:postgresql://user:secret@host/db")
        )

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), problem.status)
        assertEquals("Unexpected server error", problem.detail)
    }
}
