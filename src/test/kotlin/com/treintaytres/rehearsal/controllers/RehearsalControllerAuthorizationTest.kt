package com.treintaytres.rehearsal.controllers

import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.requests.RehearsalStateRequestDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto
import com.treintaytres.rehearsal.models.State
import com.treintaytres.rehearsal.services.RehearsalService
import com.treintaytres.user.models.Role
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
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
import java.time.Instant
import java.time.LocalTime

/**
 * Rehearsals are writable by `ADMIN` and `GROUP_LEADER` only; reading is open to any
 * authenticated user. Before this contract existed the controller carried no annotation,
 * so any authenticated musician could create, edit and delete rehearsals.
 */
@SpringJUnitConfig(RehearsalControllerAuthorizationTest.Config::class)
class RehearsalControllerAuthorizationTest {
    @Autowired
    private lateinit var controller: RehearsalController

    @Autowired
    private lateinit var service: RehearsalService

    @AfterEach
    fun clearState() {
        SecurityContextHolder.clearContext()
        Mockito.reset(service)
    }

    @Test
    fun `musicians cannot create, modify or delete rehearsals`() {
        authenticateAs(Role.MUSICIAN)
        val request = request()

        assertThrows(AccessDeniedException::class.java) { controller.create(request) }
        assertThrows(AccessDeniedException::class.java) { controller.addPersons(7L, setOf(3L)) }
        assertThrows(AccessDeniedException::class.java) { controller.removePersons(7L, setOf(3L)) }
        assertThrows(AccessDeniedException::class.java) { controller.delete(7L) }
        assertThrows(AccessDeniedException::class.java) { controller.update(7L, request) }
        assertThrows(AccessDeniedException::class.java) { controller.changeState(7L, stateRequest()) }

        Mockito.verifyNoInteractions(service)
    }

    @Test
    fun `admins and group leaders may create, modify and delete rehearsals`() {
        val request = request()
        listOf(Role.ADMIN, Role.GROUP_LEADER).forEach { role ->
            authenticateAs(role)
            stubSentinel(request)

            assertSentinelReaches { controller.create(request) }
            assertSentinelReaches { controller.addPersons(7L, setOf(3L)) }
            assertSentinelReaches { controller.removePersons(7L, setOf(3L)) }
            assertSentinelReaches { controller.delete(7L) }
            assertSentinelReaches { controller.update(7L, request) }
            assertSentinelReaches { controller.changeState(7L, stateRequest()) }
        }
    }

    @Test
    fun `the add and remove acknowledgements keep their baseline wording`() {
        authenticateAs(Role.ADMIN)
        assertEquals("Users added successfully", controller.addPersons(7L, setOf(3L)).body)
        assertEquals("Users removed successfully", controller.removePersons(7L, setOf(3L)).body)
    }

    @Test
    fun `any authenticated user may read rehearsals`() {
        val detail = RehearsalResponseDto(
            id = 7L,
            title = "Sectional",
            comment = "",
            date = Instant.parse("2026-01-10T18:00:00Z"),
            duration = LocalTime.of(1, 0),
            location = null,
            state = State.SCHEDULED,
            musicians = emptyList(),
            groupIds = emptyList()
        )
        Mockito.`when`(service.list()).thenReturn(emptyList())
        Mockito.`when`(service.listPersons(7L)).thenReturn(emptyList())
        Mockito.`when`(service.detail(7L)).thenReturn(detail)
        listOf(Role.MUSICIAN, Role.GROUP_LEADER, Role.ADMIN).forEach { role ->
            authenticateAs(role)

            assertEquals(emptyList<Any>(), controller.list())
            assertEquals(emptyList<Any>(), controller.listPersons(7L, false))
            assertEquals(detail, controller.detail(7L))
        }
        Mockito.verify(service, Mockito.times(3)).list()
        Mockito.verify(service, Mockito.times(3)).listPersons(7L)
        Mockito.verify(service, Mockito.times(3)).detail(7L)
    }

    private fun stubSentinel(request: RehearsalRequestDto) {
        Mockito.doThrow(IllegalArgumentException(SENTINEL)).`when`(service).save(request)
        Mockito.doThrow(IllegalArgumentException(SENTINEL)).`when`(service).addPersons(7L, setOf(3L))
        Mockito.doThrow(IllegalArgumentException(SENTINEL)).`when`(service).removePersons(7L, setOf(3L))
        Mockito.doThrow(IllegalArgumentException(SENTINEL)).`when`(service).delete(7L)
        Mockito.doThrow(IllegalArgumentException(SENTINEL)).`when`(service).update(7L, request)
        Mockito.doThrow(IllegalArgumentException(SENTINEL)).`when`(service).changeState(7L, State.IN_PROGRESS)
    }

    private fun assertSentinelReaches(call: () -> Unit) {
        val thrown = assertThrows(IllegalArgumentException::class.java) { call() }
        assertEquals(SENTINEL, thrown.message)
    }

    private fun stateRequest() = RehearsalStateRequestDto(State.IN_PROGRESS)

    private fun request() = RehearsalRequestDto(
        title = "Sectional",
        comment = "",
        date = Instant.parse("2026-01-10T18:00:00Z"),
        duration = LocalTime.of(1, 0),
        locationId = null,
        groupIds = listOf(3L)
    )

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
        fun service() = Mockito.mock(RehearsalService::class.java)

        @Bean
        fun controller(service: RehearsalService) = RehearsalController(service)
    }

    private companion object {
        const val SENTINEL = "Test sentinel"
    }
}
