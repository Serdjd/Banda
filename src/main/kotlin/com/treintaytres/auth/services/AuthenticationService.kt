package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.requests.LoginUserRequest
import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.auth.models.Token
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import org.springframework.transaction.annotation.Transactional
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service

@Service
class AuthenticationService(
    private val userRepository: UserRepository,
    private val personRepository: PersonRepository,
    private val passwordEncoder: PasswordEncoder,
    private val authenticationManager: AuthenticationManager,
    private val refreshTokenService: RefreshTokenService,
    private val tokenService: TokenService,
) {

    @Transactional
    fun signUp(dto: RegisterUserRequest, invitation: Token): Pair<User, String> {
        val group = invitation.group
            ?: throw com.treintaytres.auth.exceptions.InvalidTokenException()
        val person = personRepository.save(
            Person().apply {
                fullName = listOf(dto.username, dto.surnames)
                    .map(String::trim)
                    .filter(String::isNotEmpty)
                    .joinToString(" ")
                this.group = group
            }
        )
        val user = User().apply {
            email = dto.email
            pass = passwordEncoder.encode(dto.password)
            this.person = person
            role = Role.MUSICIAN
        }
        val resultUser = userRepository.save(user)
        val token = refreshTokenService.createToken(resultUser,"", "")
        tokenService.consumeToken(invitation.id!!, resultUser.id!!)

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
