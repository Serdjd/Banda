package com.treintaytres.user.services

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.inventory.dtos.GroupRequest
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.GroupRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import java.util.Optional

class GroupManagementServiceTest {
    @Test
    fun `group creation honors the requested active state`() {
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.save(Mockito.any(Group::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Group>(0).apply { id = 21L } }

        val response = GroupManagementService(groups, Mockito.mock(PersonRepository::class.java))
            .createGroup(GroupRequest("Inactive section", active = false))

        val saved = ArgumentCaptor.forClass(Group::class.java)
        Mockito.verify(groups).save(saved.capture())
        assertEquals(false, saved.value.active)
        assertEquals(false, response.active)
    }

    @Test
    fun `admin appointment only accepts an account belonging to the selected group`() {
        val group = Group().apply { id = 3L; name = "Winds" }
        val person = Person().apply {
            id = 8L
            fullName = "Example Musician"
            this.group = Group().apply { id = 4L; name = "Strings" }
            user = User().apply { id = 13L; role = Role.MUSICIAN }
        }
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findByIdForUpdate(3L)).thenReturn(Optional.of(group))
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))
        val service = GroupManagementService(groups, people)

        assertThrows(IllegalArgumentException::class.java) {
            service.appointLeader(3L, 8L)
        }
        Mockito.verify(groups, Mockito.never()).save(group)
    }

    @Test
    fun `appointment grants group leader role to an account in the group`() {
        val group = Group().apply { id = 3L; name = "Winds" }
        val person = Person().apply {
            id = 8L
            fullName = "Example Musician"
            this.group = group
        }
        val user = User().apply {
            id = 13L
            role = Role.MUSICIAN
            this.person = person
        }
        person.user = user
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findByIdForUpdate(3L)).thenReturn(Optional.of(group))
        Mockito.`when`(groups.save(group)).thenReturn(group)
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))

        val response = GroupManagementService(groups, people).appointLeader(3L, 8L)

        assertEquals(user, group.leader)
        assertEquals(Role.GROUP_LEADER, user.role)
        assertEquals(8L, response.leaderPersonId)
        Mockito.verify(groups).save(group)
    }

    @Test
    fun `a group cannot be assigned a second leader`() {
        val existingLeader = User().apply { id = 12L; role = Role.GROUP_LEADER }
        val group = Group().apply { id = 3L; name = "Winds"; leader = existingLeader }
        val person = Person().apply {
            id = 8L
            this.group = group
            user = User().apply { id = 13L; role = Role.MUSICIAN }
        }
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findByIdForUpdate(3L)).thenReturn(Optional.of(group))
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))

        val refused = assertThrows(InvalidRequestException::class.java) {
            GroupManagementService(groups, people).appointLeader(3L, 8L)
        }
        assertEquals("Group 3 already has a leader", refused.message)
        Mockito.verify(groups, Mockito.never()).save(group)
    }

    @Test
    fun `a user who already leads another group is refused`() {
        val group = Group().apply { id = 3L; name = "Winds" }
        val person = Person().apply {
            id = 8L
            this.group = group
            user = User().apply { id = 13L; role = Role.MUSICIAN }
        }
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findByIdForUpdate(3L)).thenReturn(Optional.of(group))
        Mockito.`when`(groups.existsByLeaderId(13L)).thenReturn(true)
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))

        val refused = assertThrows(InvalidRequestException::class.java) {
            GroupManagementService(groups, people).appointLeader(3L, 8L)
        }

        assertEquals("User 13 is already a group leader", refused.message)
        Mockito.verify(groups, Mockito.never()).save(group)
    }

    @Test
    fun `a user who already has the group leader role is refused`() {
        val group = Group().apply { id = 3L; name = "Winds" }
        val person = Person().apply {
            id = 8L
            this.group = group
            user = User().apply { id = 13L; role = Role.GROUP_LEADER }
        }
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findByIdForUpdate(3L)).thenReturn(Optional.of(group))
        Mockito.`when`(groups.existsByLeaderId(13L)).thenReturn(false)
        val people = Mockito.mock(PersonRepository::class.java)
        Mockito.`when`(people.findById(8L)).thenReturn(Optional.of(person))

        val refused = assertThrows(InvalidRequestException::class.java) {
            GroupManagementService(groups, people).appointLeader(3L, 8L)
        }

        assertEquals("User 13 already has the GROUP_LEADER role", refused.message)
        Mockito.verify(groups, Mockito.never()).save(group)
    }

    @Test
    fun `removing a group leader restores musician role`() {
        val leader = User().apply { id = 13L; role = Role.GROUP_LEADER }
        val group = Group().apply { id = 3L; name = "Winds"; this.leader = leader }
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findByIdForUpdate(3L)).thenReturn(Optional.of(group))
        val service = GroupManagementService(groups, Mockito.mock(PersonRepository::class.java))

        service.removeLeader(3L)

        assertEquals(Role.MUSICIAN, leader.role)
        assertEquals(null, group.leader)
        Mockito.verify(groups).save(group)
    }

    @Test
    fun `removing a group leader does not demote an admin`() {
        val leader = User().apply { id = 13L; role = Role.ADMIN }
        val group = Group().apply { id = 3L; name = "Winds"; this.leader = leader }
        val groups = Mockito.mock(GroupRepository::class.java)
        Mockito.`when`(groups.findByIdForUpdate(3L)).thenReturn(Optional.of(group))

        GroupManagementService(groups, Mockito.mock(PersonRepository::class.java)).removeLeader(3L)

        assertEquals(Role.ADMIN, leader.role)
        assertEquals(null, group.leader)
    }
}
