package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.requests.RegisterUserRequest
import com.treintaytres.auth.models.RefreshToken
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.repositories.RefreshTokenRepository
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.crypto.password.PasswordEncoder

class AuthenticationServiceTest {
    @Test
    fun `signup creates a musician person in the group bound to the invitation`() {
        val personRepository = Mockito.mock(PersonRepository::class.java)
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
        }

        val service = AuthenticationService(
            userRepository,
            personRepository,
            passwordEncoder,
            authenticationManager,
            refreshTokenService,
            tokenService
        )
        val request = RegisterUserRequest(
            email = "musician@example.test",
            password = "plain-password",
            username = "Ana",
            surnames = "García",
            invitationToken = "one-time-token"
        )

        val (user, refreshToken) = service.signUp(request, invitation)
        val personCaptor = ArgumentCaptor.forClass(Person::class.java)
        Mockito.verify(personRepository).save(personCaptor.capture())
        val createdPerson = personCaptor.value

        assertEquals("Ana García", createdPerson.fullName)
        assertSame(group, createdPerson.group)
        assertSame(createdPerson, user.person)
        assertEquals(Role.MUSICIAN, user.role)
        assertEquals("encoded-password", user.password)
        assertEquals(true, refreshToken.isNotBlank())
        Mockito.verify(tokenService).consumeToken(13L, 21L)
    }
}
