package com.treintaytres.auth.configs

import com.treintaytres.auth.exceptions.ApiAccessDeniedHandler
import com.treintaytres.auth.exceptions.ApiAuthenticationEntryPoint
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.authentication.AuthenticationProvider
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

@Configuration
@EnableMethodSecurity(prePostEnabled = true)
@EnableWebSecurity
class SecurityConfiguration(
    private val jwtAuthenticationFilter: JwtAuthenticationFilter,
    private val accessLogFilter: AccessLogFilter,
    private val authenticationProvider: AuthenticationProvider,
) {

    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain = http.csrf { it.disable() }
        .authorizeHttpRequests { auth ->
                auth.requestMatchers("/auth/**")
                    .permitAll()
                    // The registration page reads the played instrument types before the visitor
                    // has a session, so that one read is public; the service answers active
                    // entries only, and every other path and method keeps its own rule.
                    .requestMatchers(HttpMethod.GET, "/played-instrument-types")
                    .permitAll()
                    // The signup wizard reads the active sections before the visitor has a
                    // session (S3), so that one read is public; the service answers active
                    // sections only, and the admin listing and every write keep their own rule.
                    .requestMatchers(HttpMethod.GET, "/groups")
                    .permitAll()
                    // The generated API description is public: it documents the contract and
                    // carries no data of its own.
                    .requestMatchers("/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html")
                    .permitAll()
                    .anyRequest()
                    .authenticated()
        }
        // Without an explicit entry point an anonymous request is answered 403 with an empty body,
        // so a client cannot tell a missing session from an insufficient permission.
        .exceptionHandling { handling ->
            handling.authenticationEntryPoint(ApiAuthenticationEntryPoint)
            handling.accessDeniedHandler(ApiAccessDeniedHandler())
        }.sessionManagement { session ->
            session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
        }.authenticationProvider(authenticationProvider)
        .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter::class.java)
        // Runs after the JWT filter so the principal is already in the SecurityContext while the
        // chain runs and is still readable when the filter returns.
        .addFilterAfter(accessLogFilter, JwtAuthenticationFilter::class.java)
        .build()

    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val configuration = CorsConfiguration().apply {
            allowedOrigins = listOf("*")
            allowedMethods = listOf("*")
            allowedHeaders = listOf("Authorization", "Content-Type")
        }

        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/**", configuration)
        }
    }

}