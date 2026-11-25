package com.treintaytres.auth.configs

import com.treintaytres.auth.services.JwtService
import io.jsonwebtoken.ExpiredJwtException
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.web.servlet.HandlerExceptionResolver

class JwtAuthenticationFilterTest {

    private val jwtService = Mockito.mock(JwtService::class.java)
    private val userDetailsService = Mockito.mock(UserDetailsService::class.java)
    private val handlerExceptionResolver = Mockito.mock(HandlerExceptionResolver::class.java)
    private val request = Mockito.mock(HttpServletRequest::class.java)
    private val response = Mockito.mock(HttpServletResponse::class.java)
    private val filterChain = Mockito.mock(FilterChain::class.java)
    private val filter = JwtAuthenticationFilter(jwtService, userDetailsService, handlerExceptionResolver)

    @AfterEach
    fun clearContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `an expired access token continues the request unauthenticated`() {
        Mockito.`when`(request.getHeader("Authorization")).thenReturn("Bearer expired.access.token")
        Mockito.`when`(jwtService.extractUserName("expired.access.token"))
            .thenThrow(ExpiredJwtException(null, null, "JWT expired"))

        filter.doFilter(request, response, filterChain)

        Mockito.verify(filterChain).doFilter(request, response)
        Mockito.verify(handlerExceptionResolver, Mockito.never())
            .resolveException(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.any())
        assertNull(SecurityContextHolder.getContext().authentication)
    }

    @Test
    fun `an unusable access token still goes to the exception resolver`() {
        val failure = RuntimeException("malformed token")
        Mockito.`when`(request.getHeader("Authorization")).thenReturn("Bearer broken.token")
        Mockito.`when`(jwtService.extractUserName("broken.token")).thenThrow(failure)

        filter.doFilter(request, response, filterChain)

        Mockito.verify(handlerExceptionResolver).resolveException(request, response, null, failure)
        Mockito.verify(filterChain, Mockito.never()).doFilter(request, response)
    }
}
