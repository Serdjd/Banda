package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.dtos.CategoryCreateRequest
import com.treintaytres.inventory.models.ItemCategory
import com.treintaytres.inventory.services.CategoryService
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

@SpringJUnitConfig(CategoryAuthorizationTest.Config::class)
class CategoryAuthorizationTest {
    @Autowired
    private lateinit var controller: CategoryController

    @Autowired
    private lateinit var service: CategoryService

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `non-admins cannot create categories`() {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            "test-user",
            null,
            listOf(SimpleGrantedAuthority("ROLE_MUSICIAN"))
        )

        assertThrows(AccessDeniedException::class.java) {
            controller.createCategory(CategoryCreateRequest("CL", "Clarinets", ItemCategory.INSTRUMENT))
        }
        Mockito.verify(service, Mockito.never()).createCategory(
            CategoryCreateRequest("CL", "Clarinets", ItemCategory.INSTRUMENT)
        )
    }

    @Configuration
    @EnableMethodSecurity
    class Config {
        @Bean
        fun service() = Mockito.mock(CategoryService::class.java)

        @Bean
        fun controller(service: CategoryService) = CategoryController(service)
    }
}
