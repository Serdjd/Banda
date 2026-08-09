package com.treintaytres.auth.configs

import com.treintaytres.user.repositories.UserRepository
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.authentication.dao.DaoAuthenticationProvider
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration
import org.springframework.security.core.userdetails.UserDetailsService
import org.springframework.security.core.userdetails.UsernameNotFoundException
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder

@Configuration
class ApplicationConfiguration(
    private val userRepository: UserRepository
) {

    @Bean
    fun userDetailsService() = UserDetailsService { userName ->
        userRepository.findByEmail(userName) ?: throw UsernameNotFoundException("User not found")
    }

    @Bean
    fun passwordEncoder() = BCryptPasswordEncoder()

    @Bean
    fun authenticationManager(config: AuthenticationConfiguration) = config.authenticationManager

    @Bean
    fun authenticationProvider() = DaoAuthenticationProvider(userDetailsService())
        .apply {
            setPasswordEncoder(passwordEncoder())
        }

}