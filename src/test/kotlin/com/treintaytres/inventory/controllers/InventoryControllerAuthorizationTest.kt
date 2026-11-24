package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.dtos.InstrumentCreationDto
import com.treintaytres.inventory.services.ItemService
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

@SpringJUnitConfig(InventoryControllerAuthorizationTest.Config::class)
class InventoryControllerAuthorizationTest {
    @Autowired
    private lateinit var controller: ItemController

    @Autowired
    private lateinit var itemService: ItemService

    @BeforeEach
    fun clearServiceInvocations() {
        Mockito.clearInvocations(itemService)
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `musicians cannot create inventory items`() {
        authenticateAs(Role.MUSICIAN)
        val request = InstrumentCreationDto(4L, "Clarinet", "Example")

        assertThrows(AccessDeniedException::class.java) {
            controller.createInstrument(request)
        }
        Mockito.verify(itemService, Mockito.never()).createInstrument(request)
    }

    @Test
    fun `admins and group leaders may create inventory items`() {
        val request = InstrumentCreationDto(4L, "Clarinet", "Example")
        Mockito.`when`(itemService.createInstrument(request))
            .thenThrow(IllegalArgumentException("Test sentinel"))

        listOf(Role.ADMIN, Role.GROUP_LEADER).forEach { role ->
            authenticateAs(role)
            assertThrows(IllegalArgumentException::class.java) {
                controller.createInstrument(request)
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
        fun itemService() = Mockito.mock(ItemService::class.java)

        @Bean
        fun controller(itemService: ItemService) = ItemController(
            itemService,
            Mockito.mock(com.treintaytres.inventory.services.InventoryOperationsService::class.java)
        )
    }
}
