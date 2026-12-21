package com.treintaytres.auth.exceptions

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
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
    private val adviceLogger = LoggerFactory.getLogger(GlobalExceptionHandler::class.java) as Logger
    private val logAppender = ListAppender<ILoggingEvent>()

    @BeforeEach
    fun attachLogAppender() {
        logAppender.start()
        adviceLogger.addAppender(logAppender)
    }

    @AfterEach
    fun detachLogAppender() {
        adviceLogger.detachAppender(logAppender)
    }

    @Test
    fun `a spring security denial answers forbidden`() {
        val problem = advice.handleException(
            AuthorizationDeniedException("Access Denied", AuthorizationDecision(false)),
            MockHttpServletRequest("GET", "/items")
        )

        assertEquals(HttpStatus.FORBIDDEN.value(), problem.status)
        assertEquals("Access Denied", problem.detail)
    }

    @Test
    fun `a spring access denied exception answers forbidden`() {
        val problem = advice.handleException(
            org.springframework.security.access.AccessDeniedException("Access Denied"),
            MockHttpServletRequest("GET", "/items")
        )

        assertEquals(HttpStatus.FORBIDDEN.value(), problem.status)
    }

    @Test
    fun `the kotlin io type of the same name is not the security branch`() {
        val problem = advice.handleException(
            kotlin.io.AccessDeniedException(java.io.File("item.txt"), null, "denied"),
            MockHttpServletRequest("GET", "/items")
        )

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), problem.status)
    }

    // S1: `require(...)` throws IllegalArgumentException, which is the dominant validation
    // convention in this repository, so it answers invalid input instead of a server fault.
    @Test
    fun `a require failure answers bad request with its own message`() {
        val problem = advice.handleException(
            IllegalArgumentException("Instrument name must not be blank"),
            MockHttpServletRequest("GET", "/items")
        )

        assertEquals(HttpStatus.BAD_REQUEST.value(), problem.status)
        assertEquals("Instrument name must not be blank", problem.detail)
        assertEquals("The request is not valid", problem.properties?.get("description"))
    }

    @Test
    fun `an unexpected failure never echoes its message`() {
        val problem = advice.handleException(
            IllegalStateException("jdbc:postgresql://user:secret@host/db"),
            MockHttpServletRequest("GET", "/items")
        )

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), problem.status)
        assertEquals("Unexpected server error", problem.detail)
    }

    // S2: a handled 4xx is logged as one WARN with the request context and detail, and no
    // stack trace: only an unexpected failure deserves one.
    @Test
    fun `a rejected request is logged as a warning without a stack trace`() {
        val request = MockHttpServletRequest("PUT", "/items/4")
        request.queryString = "access_token=secret"

        advice.handleException(InvalidRequestException("Item name must not be blank"), request)

        val event = logAppender.list.single()
        assertEquals(Level.WARN, event.level)
        val message = event.formattedMessage
        assertTrue(message.contains("PUT"), "message names the method: $message")
        assertTrue(message.contains("/items/4"), "message names the path: $message")
        assertTrue(message.contains("400"), "message carries the status: $message")
        assertTrue(message.contains("Item name must not be blank"), "message carries the detail: $message")
        assertTrue(!message.contains("access_token"), "the query string must never be logged: $message")
        assertNull(event.throwableProxy, "a handled 4xx carries no stack trace")
    }

    // S2: an unexpected failure keeps its stack trace in the log, while the response detail
    // stays generic and never echoes the exception message.
    @Test
    fun `an unexpected failure is logged as an error with its throwable attached`() {
        val request = MockHttpServletRequest("POST", "/items")

        val problem = advice.handleException(
            IllegalStateException("jdbc:postgresql://user:secret@host/db"),
            request
        )

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR.value(), problem.status)
        assertEquals("Unexpected server error", problem.detail)

        val event = logAppender.list.single()
        assertEquals(Level.ERROR, event.level)
        val message = event.formattedMessage
        assertTrue(message.contains("POST"), "message names the method: $message")
        assertTrue(message.contains("/items"), "message names the path: $message")
        assertTrue(message.contains("500"), "message carries the status: $message")
        assertEquals(IllegalStateException::class.java.name, event.throwableProxy?.className)
        assertEquals("jdbc:postgresql://user:secret@host/db", event.throwableProxy?.message)
    }
}
