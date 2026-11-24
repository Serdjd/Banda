package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.dtos.CatalogEntryRequest
import com.treintaytres.inventory.services.CatalogManagementService
import org.junit.jupiter.api.AfterEach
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

@SpringJUnitConfig(CatalogAuthorizationTest.Config::class)
class CatalogAuthorizationTest {
    @Autowired
    private lateinit var controller: CatalogController

    @Autowired
    private lateinit var service: CatalogManagementService

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `musicians cannot mutate catalogs`() {
        authenticateAs("ROLE_MUSICIAN")

        assertThrows(AccessDeniedException::class.java) {
            controller.createLocation(CatalogEntryRequest("Storage"))
        }
        Mockito.verify(service, Mockito.never()).createLocation(CatalogEntryRequest("Storage"))
    }

    private fun authenticateAs(authority: String) {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            "test-user",
            null,
            listOf(SimpleGrantedAuthority(authority))
        )
    }

    @Configuration
    @EnableMethodSecurity
    class Config {
        @Bean
        fun service() = Mockito.mock(CatalogManagementService::class.java)

        @Bean
        fun controller(service: CatalogManagementService) = CatalogController(service)
    }
}
