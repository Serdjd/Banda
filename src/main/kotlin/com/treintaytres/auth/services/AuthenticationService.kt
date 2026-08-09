package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.requests.LoginUserRequest
import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

@Service
class AuthenticationService(
    private val userRepository: UserRepository,
    private val passwordEncoder: PasswordEncoder,
    private val authenticationManager: AuthenticationManager,
    private val refreshTokenService: RefreshTokenService,
) {

    fun signUp(dto: RegisterUserRequest): Pair<User, String> {
        val user = User().apply {
            name = dto.username
            surnames = dto.surnames
            email = dto.email
            pass = passwordEncoder.encode(dto.password)
        }
        val resultUser = userRepository.save(user)
        val token = refreshTokenService.createToken(resultUser,"", "")

        return Pair(resultUser, token)
    }

    fun authenticate(dto: LoginUserRequest): Pair<User, String> {
        authenticationManager.authenticate(
            UsernamePasswordAuthenticationToken(
                dto.email,
                dto.password
            )
        )
        val user = userRepository.findByEmail(dto.email) ?: throw Exception()
        val token = refreshTokenService.createToken(user,"", "")

        return Pair(user, token)
    }

    fun refresh(
        mail: String,
        currentRefreshToken: String
    ): Pair<User, String> {
        val currentUser = userRepository.findByEmailAndRefreshToken(mail, currentRefreshToken)
        ?: throw Exception()

        return Pair(currentUser, refreshTokenService.refresh(currentRefreshToken))
    }

}