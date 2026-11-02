package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.auth.models.RefreshToken
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.repositories.RefreshTokenRepository
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import com.treintaytres.user.models.PlayedInstrumentType
import com.treintaytres.user.repositories.PlayedInstrumentTypeRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.crypto.password.PasswordEncoder

class AuthenticationServiceTest {
    @Test
    fun `signup creates a musician person in the group bound to the invitation`() {
        val personRepository = Mockito.mock(PersonRepository::class.java)
        val playedInstrumentTypeRepository = Mockito.mock(PlayedInstrumentTypeRepository::class.java)
        val altoType = PlayedInstrumentType().apply { id = 31L; name = "Alto saxophone" }
        val clarinetType = PlayedInstrumentType().apply { id = 32L; name = "Clarinet" }
        Mockito.`when`(playedInstrumentTypeRepository.findAllById(setOf(31L, 32L)))
            .thenReturn(listOf(altoType, clarinetType))
        val userRepository = Mockito.mock(UserRepository::class.java)
        val passwordEncoder = Mockito.mock(PasswordEncoder::class.java)
        val authenticationManager = Mockito.mock(AuthenticationManager::class.java)
        val tokenService = Mockito.mock(TokenService::class.java)
        val refreshTokenRepository = Mockito.mock(RefreshTokenRepository::class.java)
        Mockito.`when`(refreshTokenRepository.save(Mockito.any(RefreshToken::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<RefreshToken>(0) }
        val refreshTokenService = RefreshTokenService(refreshTokenRepository)
        val group = Group().apply {
            id = 7L
            name = "Clarinet section"
        }

        Mockito.`when`(passwordEncoder.encode("plain-password")).thenReturn("encoded-password")
        Mockito.`when`(personRepository.save(Mockito.any(Person::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Person>(0) }
        Mockito.`when`(userRepository.save(Mockito.any(User::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<User>(0).apply { id = 21L } }
        val invitation = Token().apply {
            id = 13L
            this.group = group
            inviteeEmail = "musician@example.test"
        }

        val service = AuthenticationService(
            userRepository,
            personRepository,
            passwordEncoder,
            authenticationManager,
            refreshTokenService,
            tokenService,
            playedInstrumentTypeRepository
        )
        val request = RegisterUserRequest(
            email = "musician@example.test",
            password = "plain-password",
            username = "Ana",
            surnames = "García",
            invitationToken = "one-time-token",
            phone = "1234567890",
            playedInstrumentTypeIds = setOf(31L, 32L)
        )

        val (user, refreshToken) = service.signUp(request, invitation)
        val personCaptor = ArgumentCaptor.forClass(Person::class.java)
        Mockito.verify(personRepository).save(personCaptor.capture())
        val createdPerson = personCaptor.value

        assertEquals("Ana García", createdPerson.fullName)
        assertSame(group, createdPerson.group)
        assertEquals("1234567890", createdPerson.phone)
        assertEquals(setOf(31L, 32L), createdPerson.playedInstrumentTypes.map { it.id }.toSet())
        assertSame(createdPerson, user.person)
        assertEquals(Role.MUSICIAN, user.role)
        assertEquals("encoded-password", user.password)
        assertEquals(true, refreshToken.isNotBlank())
        Mockito.verify(tokenService).consumeToken(13L, 21L)
    }

    @Test
    fun `signup rejects an email different from the invited address before persisting`() {
        val personRepository = Mockito.mock(PersonRepository::class.java)
        val userRepository = Mockito.mock(UserRepository::class.java)
        val tokenService = Mockito.mock(TokenService::class.java)
        val invitation = Token().apply {
            id = 13L
            group = Group().apply { id = 7L; name = "Clarinet section" }
            inviteeEmail = "invitee@example.test"
        }
        val service = createService(personRepository, userRepository, tokenService)

        assertThrows(InvalidTokenException::class.java) {
            service.signUp(
                RegisterUserRequest(
                    email = "other@example.test",
                    password = "plain-password",
                    username = "Ana",
                    surnames = "García",
                    invitationToken = "one-time-token",
                    phone = "1234567890"
                ),
                invitation
            )
        }

        Mockito.verify(personRepository, Mockito.never()).save(Mockito.any(Person::class.java))
        Mockito.verify(userRepository, Mockito.never()).save(Mockito.any(User::class.java))
        Mockito.verify(tokenService, Mockito.never()).consumeToken(13L, 21L)
    }

    @Test
    fun `signup rejects legacy invitation without recipient address`() {
        val personRepository = Mockito.mock(PersonRepository::class.java)
        val userRepository = Mockito.mock(UserRepository::class.java)
        val tokenService = Mockito.mock(TokenService::class.java)
        val invitation = Token().apply {
            id = 13L
            group = Group().apply { id = 7L; name = "Clarinet section" }
        }

        assertThrows(InvalidTokenException::class.java) {
            createService(personRepository, userRepository, tokenService).signUp(
                RegisterUserRequest(
                    email = "invitee@example.test",
                    password = "plain-password",
                    username = "Ana",
                    surnames = "García",
                    invitationToken = "one-time-token",
                    phone = "1234567890"
                ),
                invitation
            )
        }
        Mockito.verify(personRepository, Mockito.never()).save(Mockito.any(Person::class.java))
        Mockito.verify(tokenService, Mockito.never()).consumeToken(13L, 21L)
    }

    @Test
    fun `signup rejects invitation after its selected group becomes inactive`() {
        val personRepository = Mockito.mock(PersonRepository::class.java)
        val userRepository = Mockito.mock(UserRepository::class.java)
        val tokenService = Mockito.mock(TokenService::class.java)
        val invitation = Token().apply {
            id = 13L
            group = Group().apply { id = 7L; name = "Inactive section"; active = false }
            inviteeEmail = "invitee@example.test"
        }

        assertThrows(InvalidTokenException::class.java) {
            createService(personRepository, userRepository, tokenService).signUp(
                RegisterUserRequest(
                    email = "invitee@example.test",
                    password = "plain-password",
                    username = "Ana",
                    surnames = "García",
                    invitationToken = "one-time-token",
                    phone = "1234567890"
                ),
                invitation
            )
        }
        Mockito.verify(personRepository, Mockito.never()).save(Mockito.any(Person::class.java))
        Mockito.verify(tokenService, Mockito.never()).consumeToken(13L, 21L)
    }

    @Test
    fun `signup requires phone length to fit the existing database column`() {
        listOf("", "   ", "1234567890123").forEach { phone ->
            val personRepository = Mockito.mock(PersonRepository::class.java)
            val userRepository = Mockito.mock(UserRepository::class.java)
            val tokenService = Mockito.mock(TokenService::class.java)
            val invitation = Token().apply {
                id = 13L
                group = Group().apply { id = 7L; name = "Clarinet section" }
                inviteeEmail = "invitee@example.test"
            }

            assertThrows(IllegalArgumentException::class.java) {
                createService(personRepository, userRepository, tokenService).signUp(
                    RegisterUserRequest(
                        email = "invitee@example.test",
                        password = "plain-password",
                        username = "Ana",
                        surnames = "García",
                        invitationToken = "one-time-token",
                        phone = phone
                    ),
                    invitation
                )
            }
            Mockito.verify(personRepository, Mockito.never()).save(Mockito.any(Person::class.java))
            Mockito.verify(tokenService, Mockito.never()).consumeToken(13L, 21L)
        }
    }

    @Test
    fun `signup rejects inactive played instrument types`() {
        val inactiveType = PlayedInstrumentType().apply { id = 31L; name = "Retired type"; active = false }
        val playedInstrumentTypeRepository = Mockito.mock(PlayedInstrumentTypeRepository::class.java)
        Mockito.`when`(playedInstrumentTypeRepository.findAllById(setOf(31L))).thenReturn(listOf(inactiveType))
        val personRepository = Mockito.mock(PersonRepository::class.java)
        val userRepository = Mockito.mock(UserRepository::class.java)
        val tokenService = Mockito.mock(TokenService::class.java)
        val invitation = Token().apply {
            id = 13L
            group = Group().apply { id = 7L; name = "Clarinet section" }
            inviteeEmail = "invitee@example.test"
        }

        assertThrows(IllegalArgumentException::class.java) {
            createService(personRepository, userRepository, tokenService, playedInstrumentTypeRepository).signUp(
                RegisterUserRequest(
                    email = "invitee@example.test",
                    password = "plain-password",
                    username = "Ana",
                    surnames = "García",
                    invitationToken = "one-time-token",
                    phone = "1234567890",
                    playedInstrumentTypeIds = setOf(31L)
                ),
                invitation
            )
        }
        Mockito.verify(personRepository, Mockito.never()).save(Mockito.any(Person::class.java))
        Mockito.verify(tokenService, Mockito.never()).consumeToken(13L, 21L)
    }

    private fun createService(
        personRepository: PersonRepository,
        userRepository: UserRepository,
        tokenService: TokenService,
        playedInstrumentTypeRepository: PlayedInstrumentTypeRepository =
            Mockito.mock(PlayedInstrumentTypeRepository::class.java)
    ) = AuthenticationService(
        userRepository,
        personRepository,
        Mockito.mock(PasswordEncoder::class.java),
        Mockito.mock(AuthenticationManager::class.java),
        RefreshTokenService(Mockito.mock(RefreshTokenRepository::class.java)),
        tokenService,
        playedInstrumentTypeRepository
    )
}
