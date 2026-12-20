package com.treintaytres.user.services

import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito

class UserServiceImplTest {
    @Test
    fun `profile maps a fetched user to safe frontend fields`() {
        val person = Person().apply {
            id = 5L
            fullName = "Example Musician"
            group = Group().apply { id = 41L }
        }
        val user = User().apply {
            id = 12L
            email = "person@example.test"
            pass = "private-hash"
            role = Role.GROUP_LEADER
            active = true
            this.person = person
        }
        val repository = Mockito.mock(UserRepository::class.java)
        Mockito.`when`(repository.findByIdWithPerson(12L)).thenReturn(user)

        val profile = UserServiceImpl(repository).profile(12L)

        assertEquals(12L, profile.id)
        assertEquals("Example Musician", profile.name)
        assertEquals("person@example.test", profile.email)
        assertEquals(Role.GROUP_LEADER, profile.role, "the role is answered as stored")
        assertTrue(profile.active, "an active account is answered active")
        assertEquals(5L, profile.personId, "the profile names the person behind the login")
        assertEquals(41L, profile.groupId, "and that person's section")
    }

    @Test
    fun `a login with no linked person answers two nulls`() {
        val user = User().apply {
            id = 12L
            email = "unlinked@example.test"
            pass = "private-hash"
            role = Role.MUSICIAN
            active = false
        }
        val repository = Mockito.mock(UserRepository::class.java)
        Mockito.`when`(repository.findByIdWithPerson(12L)).thenReturn(user)

        val profile = UserServiceImpl(repository).profile(12L)

        assertFalse(profile.active, "a deactivated account is answered inactive")
        assertNull(profile.personId, "an account created before the person registers has no person")
        assertNull(profile.groupId, "and therefore no section")
        assertEquals(Role.MUSICIAN, profile.role)
    }
}
