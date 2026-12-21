package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.requests.LoginUserRequest
import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.auth.exceptions.TokenAlreadyUsedException
import com.treintaytres.auth.models.Token
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.GroupRepository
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
    private val groupRepository: GroupRepository,
) {

    @Transactional(rollbackFor = [TokenAlreadyUsedException::class])
    fun signUp(dto: RegisterUserRequest, invitation: Token): Pair<User, String> {
        val invitedEmail = invitation.inviteeEmail?.trim()?.takeIf(String::isNotEmpty)
            ?: throw com.treintaytres.auth.exceptions.InvalidTokenException()
        if (!invitedEmail.equals(dto.email.trim(), ignoreCase = true)) {
            throw com.treintaytres.auth.exceptions.InvalidTokenException()
        }
        // S1/S2: the invitation may carry no section — it asked only for the email — so only a
        // section it does specify is checked here. The section of a new member is decided below.
        val invitationGroup = invitation.group
        if (invitationGroup != null && !invitationGroup.active) {
            throw com.treintaytres.auth.exceptions.InvalidTokenException()
        }
        val phone = dto.phone.trim()
        require(phone.isNotEmpty()) { "Phone is required for registration" }
        require(phone.length <= 12) { "Phone must not exceed 12 characters" }
        val playedInstrumentTypes = playedInstrumentTypeRepository.findAllById(dto.playedInstrumentTypeIds).toList()
        require(
            playedInstrumentTypes.size == dto.playedInstrumentTypeIds.size &&
                playedInstrumentTypes.all(PlayedInstrumentType::active)
        ) { "All selected played instrument types must exist and be active" }
        // The member is created by an administrator and the registration attaches the account to
        // that row — the owner's rule, verbatim: «él crea las personas con teléfono y, cuando se
        // registren, les pida el teléfono y automáticamente se linkee el usuario con la persona que
        // ya tenía creada». Registration therefore never creates a member: doing so duplicated one
        // per signup and left the account attached to a row nobody had reviewed.
        //
        // The phone is compared by its digits, because it is typed by hand in both places and
        // `600 777 321` and `600777321` are the same phone to a person.
        val fullName = listOf(dto.username, dto.surnames)
            .map(String::trim)
            .filter(String::isNotEmpty)
            .joinToString(" ")
        val person = resolvePerson(phone, fullName, invitationGroup, dto.groupId, playedInstrumentTypes)

        // The administrator's record wins: registration only fills the instruments when the member
        // has none yet, and never renames the member or moves them to another section.
        if (person.playedInstrumentTypes.isEmpty() && playedInstrumentTypes.isNotEmpty()) {
            person.playedInstrumentTypes = playedInstrumentTypes.toMutableSet()
            // S10: whoever plays an instrument has one primary, and `V5`'s backfill rule — the
            // lowest `played_instrument_type_id` of the member's own instruments — is the only
            // choice that is stable, total and independent of row order, so registration applies
            // the same rule instead of opening a second one.
            person.primaryPlayedInstrumentType = playedInstrumentTypes.minByOrNull { it.id }
            personRepository.save(person)
        }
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

    /**
     * The member this registration belongs to, created when nobody holds the phone yet.
     *
     * The owner's rule, verbatim: «la idea era que si cuando alguien se registra, el sistema
     * encuentra que había alguien con ese mismo teléfono y sin user, linkea el usuario con la
     * persona. Y que si no lo encuentra, le deje registrarse y se cree tanto user como person».
     *
     * A member that already has an account is the one refusal left: `user.person_id` is unique, and
     * a second account for the same member is not a registration, it is a retry of one that
     * worked. A tie is refused too — the stored data holds duplicate phones, and choosing one
     * would attach the account to whichever row the planner returned first.
     */
    private fun resolvePerson(
        phone: String,
        fullName: String,
        invitationGroup: Group?,
        signupGroupId: Long?,
        playedInstrumentTypes: List<PlayedInstrumentType>
    ): Person {
        val digits = phone.filter(Char::isDigit)

        // Two registrations with the same phone must not both find nobody and both create a member:
        // the lock serialises the decision by number, the way the invitation is serialised by address.
        personRepository.lockMemberFor(digits)

        val matches = personRepository.findByPhoneDigits(digits)
        if (matches.size > 1) {
            throw InvalidRequestException(
                "More than one member is registered with phone $phone; an administrator has to " +
                    "leave one of them with that phone before the account is registered"
            )
        }

        val existing = matches.singleOrNull()
        if (existing != null) {
            if (userRepository.findByPersonId(existing.id) != null) {
                throw InvalidRequestException(
                    "The member registered with phone $phone already has an account"
                )
            }
            return existing
        }

        // Nobody holds the phone: the person the owner did not create is created here, from what the
        // registration declares, and the account attaches to it. The invitation's section wins
        // when it names one; otherwise the section is the one the registration chose (S2).
        val group = invitationGroup ?: chosenGroup(phone, signupGroupId)
        return personRepository.save(
            Person().apply {
                this.fullName = fullName
                this.phone = phone
                this.group = group
                this.playedInstrumentTypes = playedInstrumentTypes.toMutableSet()
                // S10: whoever plays an instrument has one primary, and `V5`'s backfill rule — the
                // lowest `played_instrument_type_id` of the member's own instruments — is the only
                // choice that is stable, total and independent of row order, so registration applies
                // the same rule instead of opening a second one.
                this.primaryPlayedInstrumentType = playedInstrumentTypes.minByOrNull { it.id }
            }
        )
    }

    /**
     * The section a new member takes when the invitation names none (S2).
     *
     * The person has no member record yet, so the section has to be stated at signup: missing,
     * unknown or inactive sections are refused with a 400 whose detail names the case. A member
     * that already exists never reaches this — it keeps its own section.
     */
    private fun chosenGroup(phone: String, signupGroupId: Long?): Group {
        val requested = signupGroupId ?: throw InvalidRequestException(
            "No member with phone $phone exists yet, so the registration must choose a section"
        )
        val group = groupRepository.findById(requested).orElseThrow {
            InvalidRequestException("The chosen section $requested does not exist")
        }
        if (!group.active) {
            throw InvalidRequestException("The chosen section ${group.name} is not active")
        }
        return group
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
