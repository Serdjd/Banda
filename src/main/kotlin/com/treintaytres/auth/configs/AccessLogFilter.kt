package com.treintaytres.auth.configs

import com.treintaytres.user.models.User
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.core.userdetails.UserDetails
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/**
 * S1: one INFO line per HTTP request with method, path, status, duration and authenticated
 * user. The query string, headers, bodies and tokens are never logged.
 */
@Component
class AccessLogFilter : OncePerRequestFilter() {

    private val accessLogger = LoggerFactory.getLogger(AccessLogFilter::class.java)

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val startedAt = System.nanoTime()
        try {
            filterChain.doFilter(request, response)
        } finally {
            val durationMs = (System.nanoTime() - startedAt) / 1_000_000
            accessLogger.info(
                "HTTP {} {} -> {} ({}ms) user={}",
                request.method,
                request.requestURI,
                response.status,
                durationMs,
                authenticatedUser(),
            )
        }
    }

    private fun authenticatedUser(): String {
        val authentication = SecurityContextHolder.getContext().authentication
        if (authentication == null || authentication is AnonymousAuthenticationToken) {
            return "-"
        }
        return when (val principal = authentication.principal) {
            is User -> principal.email ?: "-"
            is UserDetails -> principal.username
            is String -> principal
            else -> authentication.name ?: "-"
        }
    }
}
