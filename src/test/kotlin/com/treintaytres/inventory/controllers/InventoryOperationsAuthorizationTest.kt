package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.dtos.PersonItemAssignmentRequest
import com.treintaytres.inventory.services.InventoryOperationsService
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

@SpringJUnitConfig(InventoryOperationsAuthorizationTest.Config::class)
class InventoryOperationsAuthorizationTest {
    @Autowired
    private lateinit var controller: InventoryOperationsController

    @Autowired
    private lateinit var operations: InventoryOperationsService

    @BeforeEach
    fun clearOperationsInvocations() {
        Mockito.clearInvocations(operations)
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `musicians cannot assign inventory`() {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            "test-user", null, listOf(SimpleGrantedAuthority("ROLE_MUSICIAN"))
        )
        val request = PersonItemAssignmentRequest(8L, 22L)

        assertThrows(AccessDeniedException::class.java) {
            controller.assignInstrument(request)
        }
        Mockito.verify(operations, Mockito.never()).assignInstrument(8L, 22L)
    }

    @Test
    fun `admins and group leaders may assign inventory`() {
        val request = PersonItemAssignmentRequest(8L, 22L)
        Mockito.`when`(operations.assignInstrument(8L, 22L))
            .thenThrow(IllegalArgumentException("Test sentinel"))

        listOf(Role.ADMIN, Role.GROUP_LEADER).forEach { role ->
            SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
                "test-user", null, listOf(SimpleGrantedAuthority("ROLE_${role.name}"))
            )
            assertThrows(IllegalArgumentException::class.java) {
                controller.assignInstrument(request)
            }
        }
    }

    @Configuration
    @EnableMethodSecurity
    class Config {
        @Bean
        fun operations() = Mockito.mock(InventoryOperationsService::class.java)

        @Bean
        fun controller(operations: InventoryOperationsService) =
            InventoryOperationsController(operations, Mockito.mock(com.treintaytres.inventory.services.ItemService::class.java))
    }
}
