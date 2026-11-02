package com.treintaytres.user.controllers

import com.treintaytres.inventory.dtos.GroupLeaderRequest
import com.treintaytres.user.services.GroupManagementService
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

@SpringJUnitConfig(GroupAuthorizationTest.Config::class)
class GroupAuthorizationTest {
    @Autowired
    private lateinit var controller: GroupController

    @Autowired
    private lateinit var service: GroupManagementService

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `non-admins cannot appoint a group leader`() {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(
            "test-user",
            null,
            listOf(SimpleGrantedAuthority("ROLE_GROUP_LEADER"))
        )

        assertThrows(AccessDeniedException::class.java) {
            controller.appointLeader(3L, GroupLeaderRequest(8L))
        }
        Mockito.verify(service, Mockito.never()).appointLeader(3L, 8L)
    }

    @Configuration
    @EnableMethodSecurity
    class Config {
        @Bean
        fun service() = Mockito.mock(GroupManagementService::class.java)

        @Bean
        fun controller(service: GroupManagementService) = GroupController(service)
    }
}
