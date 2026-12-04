package com.treintaytres.rehearsal.controllers

import com.treintaytres.rehearsal.dtos.requests.TakeAttendanceRequestDto
import com.treintaytres.rehearsal.dtos.requests.UpdateAttendanceRequestDto
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.services.PersonRehearsalService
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

/**
 * Marking a batch of members is `ADMIN` / `GROUP_LEADER` work; a member answers for their
 * own row through the single-attendance endpoint, which needs no role.
 */
@SpringJUnitConfig(PersonRehearsalControllerAuthorizationTest.Config::class)
class PersonRehearsalControllerAuthorizationTest {
    @Autowired
    private lateinit var controller: PersonRehearsalController

    @Autowired
    private lateinit var service: PersonRehearsalService

    @AfterEach
    fun clearState() {
        SecurityContextHolder.clearContext()
        Mockito.reset(service)
    }

    @Test
    fun `musicians cannot mark a batch of members`() {
        authenticateAs(Role.MUSICIAN)

        assertThrows(AccessDeniedException::class.java) { controller.takeAttendance(takeAttendance()) }

        Mockito.verifyNoInteractions(service)
    }

    @Test
    fun `admins and group leaders may mark a batch of members`() {
        val request = takeAttendance()
        listOf(Role.ADMIN, Role.GROUP_LEADER).forEach { role ->
            authenticateAs(role)
            Mockito.doThrow(IllegalArgumentException(SENTINEL)).`when`(service).takeAttendance(request)

            val thrown = assertThrows(IllegalArgumentException::class.java) { controller.takeAttendance(request) }
            assertEquals(SENTINEL, thrown.message)
        }
    }

    @Test
    fun `any authenticated user may answer for their own row`() {
        val request = UpdateAttendanceRequestDto(7L, Attendance.CONFIRMED)
        listOf(Role.MUSICIAN, Role.GROUP_LEADER, Role.ADMIN).forEach { role ->
            authenticateAs(role)
            Mockito.doThrow(IllegalArgumentException(SENTINEL)).`when`(service).updateAttendance(request)

            val thrown = assertThrows(IllegalArgumentException::class.java) { controller.updateAttendance(request) }
            assertEquals(SENTINEL, thrown.message)
        }
    }

    private fun takeAttendance() = TakeAttendanceRequestDto(
        id = 7L,
        users = listOf(TakeAttendanceRequestDto.Member(3L, Attendance.ATTENDED))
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
        fun service() = Mockito.mock(PersonRehearsalService::class.java)

        @Bean
        fun controller(service: PersonRehearsalService) = PersonRehearsalController(service)
    }

    private companion object {
        const val SENTINEL = "Test sentinel"
    }
}
