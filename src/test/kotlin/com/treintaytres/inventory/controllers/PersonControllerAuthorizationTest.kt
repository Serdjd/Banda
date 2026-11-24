package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.dtos.PersonUpsertRequest
import com.treintaytres.inventory.services.PersonService
import com.treintaytres.user.models.Role
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig

@SpringJUnitConfig(PersonControllerAuthorizationTest.Config::class)
class PersonControllerAuthorizationTest {
    @Autowired
    private lateinit var controller: PersonController

    @Autowired
    private lateinit var service: PersonService

    @BeforeEach
    fun clearServiceInvocations() {
        Mockito.clearInvocations(service)
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `musicians cannot create people`() {
        authenticateAs(Role.MUSICIAN)

        assertThrows(AccessDeniedException::class.java) {
            controller.createPerson(PersonUpsertRequest("New Musician", 3L, "1234567890"))
        }
        Mockito.verify(service, Mockito.never()).createPerson(PersonUpsertRequest("New Musician", 3L, "1234567890"))
    }

    @Test
    fun `admins and group leaders may create people`() {
        val request = PersonUpsertRequest("New Musician", 3L, "1234567890")
        Mockito.`when`(service.createPerson(request))
            .thenThrow(IllegalArgumentException("Test sentinel"))
        listOf(Role.ADMIN, Role.GROUP_LEADER).forEach { role ->
            authenticateAs(role)

            assertThrows(IllegalArgumentException::class.java) {
                controller.createPerson(request)
            }
        }
    }

    private fun authenticateAs(role: Role) {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            "test-user",
            null,
            listOf(SimpleGrantedAuthority("ROLE_${role.name}"))
        )
    }

    @Configuration
    @EnableMethodSecurity
    class Config {
        @Bean
        fun service() = Mockito.mock(PersonService::class.java)

        @Bean
        fun controller(service: PersonService) = PersonController(service)
    }
}
