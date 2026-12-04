package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.requests.LoginUserRequest
import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.auth.exceptions.TokenAlreadyUsedException
import com.treintaytres.auth.models.Token
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import com.treintaytres.user.models.PlayedInstrumentType
import com.treintaytres.user.repositories.PlayedInstrumentTypeRepository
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
    private val playedInstrumentTypeRepository: PlayedInstrumentTypeRepository,
) {

    @Transactional(rollbackFor = [TokenAlreadyUsedException::class])
    fun signUp(dto: RegisterUserRequest, invitation: Token): Pair<User, String> {
        val invitedEmail = invitation.inviteeEmail?.trim()?.takeIf(String::isNotEmpty)
            ?: throw com.treintaytres.auth.exceptions.InvalidTokenException()
        if (!invitedEmail.equals(dto.email.trim(), ignoreCase = true)) {
            throw com.treintaytres.auth.exceptions.InvalidTokenException()
        }
        val group = invitation.group
            ?: throw com.treintaytres.auth.exceptions.InvalidTokenException()
        if (!group.active) throw com.treintaytres.auth.exceptions.InvalidTokenException()
        val phone = dto.phone.trim()
        require(phone.isNotEmpty()) { "Phone is required for registration" }
        require(phone.length <= 12) { "Phone must not exceed 12 characters" }
        val playedInstrumentTypes = playedInstrumentTypeRepository.findAllById(dto.playedInstrumentTypeIds).toList()
        require(
            playedInstrumentTypes.size == dto.playedInstrumentTypeIds.size &&
                playedInstrumentTypes.all(PlayedInstrumentType::active)
        ) { "All selected played instrument types must exist and be active" }
        val person = personRepository.save(
            Person().apply {
                fullName = listOf(dto.username, dto.surnames)
                    .map(String::trim)
                    .filter(String::isNotEmpty)
                    .joinToString(" ")
                this.group = group
                this.phone = phone
                this.playedInstrumentTypes = playedInstrumentTypes.toMutableSet()
                // S10: whoever plays an instrument has one primary, and `V5`'s backfill rule —
                // the lowest `played_instrument_type_id` of the member's own instruments — is the
                // only choice that is stable, total and independent of row order, so registration
                // applies the same rule instead of opening a second one. `V5` cannot cover this
                // row: it ran before the member existed. A member who plays nothing keeps NULL,
                // because there is no instrument to name and inventing one would be a lie.
                this.primaryPlayedInstrumentType = playedInstrumentTypes.minByOrNull { it.id }
            }
        )
        val user = User().apply {
            email = dto.email.trim()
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
        currentRefreshToken: String,
        userAgent: String,
        ipAddress: String,
    ): Pair<User, String> {
        if (currentRefreshToken.isBlank()) throw com.treintaytres.auth.exceptions.InvalidTokenException()

        return refreshTokenService.refresh(currentRefreshToken, userAgent, ipAddress)
    }

}
