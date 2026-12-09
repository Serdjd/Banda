package com.treintaytres.rehearsal.services

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.rehearsal.dtos.requests.AttendanceMarkRequestDto
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.models.PersonRehearsal
import com.treintaytres.rehearsal.models.PersonRehearsalId
import com.treintaytres.rehearsal.models.Rehearsal
import com.treintaytres.rehearsal.repository.PersonRehearsalRepository
import com.treintaytres.rehearsal.repository.RehearsalLocationRepository
import com.treintaytres.rehearsal.repository.RehearsalRepository
import com.treintaytres.shared.service.MailService
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.GroupRepository
import jakarta.persistence.EntityNotFoundException
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import java.util.Optional

class RehearsalAttendanceRulesTest {
    private val rows = mock(PersonRehearsalRepository::class.java)
    private val rehearsals = mock(RehearsalRepository::class.java)
    private val service = PersonRehearsalServiceImpl(rows, rehearsals)

    @Test
    fun `a batch naming a member who was not convoked is refused and writes nothing`() {
        signIn(Role.ADMIN, SECTION_A)
        val convoked = given(SECTION_A, MEMBER).single()
        val thrown = assertThrows(InvalidRequestException::class.java) {
            service.takeAttendance(REHEARSAL, batch(MEMBER to Attendance.ATTENDED, STRANGER to Attendance.ATTENDED))
        }
        assertEquals("Person $STRANGER is not convoked to rehearsal $REHEARSAL", thrown.message)
        assertEquals(Attendance.INVITED, convoked.attendance, "a refused batch must not touch a convoked row")
        verify(rows, never()).saveAll(anyList())
        service.takeAttendance(REHEARSAL, batch(MEMBER to Attendance.ATTENDED))
        assertEquals(Attendance.ATTENDED, convoked.attendance, "a fully convoked batch is written")
    }

    @Test
    fun `only an admin or the leader of a convoked section may mark`() {
        listOf(
            Triple(Role.ADMIN, SECTION_B, true), Triple(Role.GROUP_LEADER, SECTION_A, true),
            Triple(Role.GROUP_LEADER, SECTION_B, false), Triple(Role.GROUP_LEADER, null, false)
        ).forEach { (actorRole, section, allowed) ->
            signIn(actorRole, section)
            val convoked = given(SECTION_A, MEMBER).single()
            if (allowed) service.takeAttendance(REHEARSAL, batch(MEMBER to Attendance.ATTENDED))
            else assertThrows(AccessDeniedException::class.java) { service.takeAttendance(REHEARSAL, batch(MEMBER to Attendance.ATTENDED)) }
            assertEquals(if (allowed) Attendance.ATTENDED else Attendance.INVITED, convoked.attendance, "$actorRole in $section")
        }
    }

    @Test
    fun `a login without a person reads an empty rehearsal list`() {
        signIn(Role.MUSICIAN, null)
        val rehearsalService = RehearsalServiceImpl(rehearsals, rows, mock(PersonRepository::class.java),
            mock(GroupRepository::class.java), mock(RehearsalLocationRepository::class.java), mock(MailService::class.java))
        assertEquals(emptyList<Any>(), rehearsalService.list())
        verifyNoInteractions(rows)
    }

    private fun given(sectionId: Long, vararg persons: Long): List<PersonRehearsal> {
        val found = persons.map { personId -> PersonRehearsal().apply { id = PersonRehearsalId().apply { this.personId = personId; rehearsalId = REHEARSAL } } }
        `when`(rehearsals.findById(REHEARSAL)).thenReturn(Optional.of(Rehearsal().apply { id = REHEARSAL; groups = mutableSetOf(Group().apply { id = sectionId }) }))
        `when`(rows.findAllById(anyList())).thenReturn(found)
        return found
    }

    private fun signIn(actorRole: Role, sectionId: Long?) {
        val user = User().apply {
            id = ACTOR_USER; email = "actor@example.test"; role = actorRole
            sectionId?.let { this.person = Person().apply { id = LEADER; group = Group().apply { id = it } } }
        }
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken(user, null, emptyList())
    }

    private fun batch(vararg members: Pair<Long, Attendance>) =
        members.map { AttendanceMarkRequestDto(it.first, it.second) }

    private companion object {
        const val REHEARSAL = 7L
        const val SECTION_A = 41L
        const val SECTION_B = 42L
        const val MEMBER = 3L
        const val STRANGER = 4L
        const val ACTOR_USER = 9L
        const val LEADER = 5L
    }
}
