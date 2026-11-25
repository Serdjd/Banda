package com.treintaytres.auth.configs

import com.treintaytres.auth.services.JwtService
import io.jsonwebtoken.ExpiredJwtException
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.userdetails.UserDetails
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.web.servlet.HandlerExceptionResolver
import java.util.concurrent.atomic.AtomicInteger

/** Only a token that fails inside the filter may take the expired-token branch. */
class JwtAuthenticationFilterDownstreamExpiryTest {

    @Test
    fun `an expiry raised after the filter is not swallowed and does not re-dispatch the chain`() {
        SecurityContextHolder.clearContext()
        val jwtService = Mockito.mock(JwtService::class.java)
        val userDetailsService = Mockito.mock(UserDetailsService::class.java)
        val handlerExceptionResolver = Mockito.mock(HandlerExceptionResolver::class.java)
        val request = Mockito.mock(HttpServletRequest::class.java)
        val response = Mockito.mock(HttpServletResponse::class.java)
        val userDetails = Mockito.mock(UserDetails::class.java)
        val downstreamFailure = ExpiredJwtException(null, null, "downstream expiry")
        Mockito.`when`(request.getHeader("Authorization")).thenReturn("Bearer valid.looking.token")
        Mockito.`when`(jwtService.extractUserName("valid.looking.token")).thenReturn("user@example.test")
        Mockito.`when`(userDetailsService.loadUserByUsername("user@example.test")).thenReturn(userDetails)
        Mockito.`when`(userDetails.username).thenReturn("user@example.test")
        Mockito.`when`(userDetails.authorities).thenReturn(listOf(SimpleGrantedAuthority("ROLE_MUSICIAN")))
        Mockito.`when`(jwtService.isTokenValid("valid.looking.token", userDetails)).thenReturn(true)
        val chainCalls = AtomicInteger(0)
        val filterChain = FilterChain { _, _ ->
            if (chainCalls.getAndIncrement() == 0) throw downstreamFailure
        }

        JwtAuthenticationFilter(jwtService, userDetailsService, handlerExceptionResolver)
            .doFilter(request, response, filterChain)

        assertEquals(1, chainCalls.get(), "the chain must run once: an expiry raised downstream is not the filter's token")
        val captured = ArgumentCaptor.forClass(Exception::class.java)
        Mockito.verify(handlerExceptionResolver)
            .resolveException(Mockito.same(request), Mockito.same(response), Mockito.isNull(), captured.capture())
        assertSame(downstreamFailure, captured.value)
    }
}
