package com.treintaytres.user.services

import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.Mockito

class UserServiceImplTest {
    @Test
    fun `profile maps a fetched user to safe frontend fields`() {
        val person = Person().apply { id = 5L; fullName = "Example Musician" }
        val user = User().apply {
            id = 12L
            email = "person@example.test"
            pass = "private-hash"
            role = Role.MUSICIAN
            this.person = person
        }
        val repository = Mockito.mock(UserRepository::class.java)
        Mockito.`when`(repository.findByIdWithPerson(12L)).thenReturn(user)

        val profile = UserServiceImpl(repository).profile(12L)

        assertEquals(12L, profile.id)
        assertEquals("Example Musician", profile.name)
        assertEquals("person@example.test", profile.email)
    }
}
