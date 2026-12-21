package com.treintaytres.auth.configs

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.treintaytres.user.models.User
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder

/**
 * S1: one INFO line per HTTP request with method, path, status, duration and user, and never
 * the query string, headers, bodies or tokens.
 */
class AccessLogFilterTest {

    private val filter = AccessLogFilter()
    private val filterLogger = LoggerFactory.getLogger(AccessLogFilter::class.java) as Logger
    private val logAppender = ListAppender<ILoggingEvent>()

    @BeforeEach
    fun attachLogAppender() {
        logAppender.start()
        filterLogger.addAppender(logAppender)
    }

    @AfterEach
    fun detachLogAppender() {
        filterLogger.detachAppender(logAppender)
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `an authenticated request logs method path status duration and user`() {
        val user = User().apply { email = "musician@example.test" }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
        val request = MockHttpServletRequest("PUT", "/items/4")
        request.queryString = "access_token=secret&page=2"
        val response = MockHttpServletResponse()
        response.status = 204

        filter.doFilter(request, response, MockFilterChain())

        val event = logAppender.list.single()
        assertEquals(Level.INFO, event.level)
        val message = event.formattedMessage
        assertTrue(message.contains("PUT"), "message names the method: $message")
        assertTrue(message.contains("/items/4"), "message names the path: $message")
        assertTrue(message.contains("204"), "message carries the response status: $message")
        assertTrue(message.contains("ms"), "message carries the duration in ms: $message")
        assertTrue(message.contains("musician@example.test"), "message names the authenticated user: $message")
        assertFalse(message.contains("access_token"), "the query string must never be logged: $message")
        assertFalse(message.contains("secret"), "the query string must never be logged: $message")
        assertFalse(message.contains("page=2"), "the query string must never be logged: $message")
    }

    @Test
    fun `a token principal name is logged when the principal is not a user entity`() {
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken("leader@example.test", null, emptyList())
        val request = MockHttpServletRequest("GET", "/members")

        filter.doFilter(request, MockHttpServletResponse(), MockFilterChain())

        val message = logAppender.list.single().formattedMessage
        assertTrue(message.contains("leader@example.test"), "message names the token principal: $message")
    }

    @Test
    fun `an anonymous request logs a dash as the user`() {
        SecurityContextHolder.getContext().authentication = AnonymousAuthenticationToken(
            "key",
            "anonymousUser",
            listOf(SimpleGrantedAuthority("ROLE_ANONYMOUS"))
        )
        val request = MockHttpServletRequest("POST", "/auth/login")

        filter.doFilter(request, MockHttpServletResponse(), MockFilterChain())

        val message = logAppender.list.single().formattedMessage
        assertFalse(message.contains("GET"), "message names the method: $message")
        assertTrue(message.contains("POST"), "message names the method: $message")
        assertTrue(message.contains("/auth/login"), "message names the path: $message")
        assertTrue(message.contains("200"), "message carries the response status: $message")
        assertTrue(message.contains("ms"), "message carries the duration in ms: $message")
        assertTrue(message.endsWith("user=-"), "an anonymous request logs a dash as the user: $message")
    }

    @Test
    fun `a missing authentication logs a dash as the user`() {
        val request = MockHttpServletRequest("GET", "/played-instrument-types")

        filter.doFilter(request, MockHttpServletResponse(), MockFilterChain())

        val message = logAppender.list.single().formattedMessage
        assertTrue(message.endsWith("user=-"), "no authentication logs a dash as the user: $message")
    }

    @Test
    fun `a request whose chain throws still logs the request`() {
        val user = User().apply { email = "admin@example.test" }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
        val request = MockHttpServletRequest("DELETE", "/items/4")
        val response = MockHttpServletResponse()
        response.status = 500
        val chain = MockFilterChain(object : HttpServlet() {
            override fun service(request: HttpServletRequest, response: HttpServletResponse) {
                throw IllegalStateException("downstream failure")
            }
        })

        assertThrows(Exception::class.java) {
            filter.doFilter(request, response, chain)
        }

        val event = logAppender.list.single()
        assertEquals(Level.INFO, event.level)
        val message = event.formattedMessage
        assertTrue(message.contains("DELETE"), "message names the method: $message")
        assertTrue(message.contains("/items/4"), "message names the path: $message")
        assertTrue(message.contains("500"), "message carries the response status: $message")
        assertTrue(message.contains("ms"), "message carries the duration in ms: $message")
        assertTrue(message.contains("admin@example.test"), "message names the authenticated user: $message")
    }
}
