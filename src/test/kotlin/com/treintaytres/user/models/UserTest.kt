package com.treintaytres.user.models

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class UserTest {
    @Test
    fun `acronym falls back to email when user has no linked person`() {
        val user = User().apply { email = "leader@example.test" }

        assertEquals("LE", user.acronym())
    }

    @Test
    fun `acronym concatenates initials from the first two name parts`() {
        val person = Person().apply { fullName = "Ana García López" }
        val user = User().apply { this.person = person }

        assertEquals("AG", user.acronym())
    }

    @Test
    fun `name falls back to email when person is not linked`() {
        val user = User().apply { email = "leader@example.test" }

        assertEquals("leader@example.test", user.name)
    }

    @Test
    fun `group leader is a supported authentication role`() {
        assertEquals("GROUP_LEADER", Role.valueOf("GROUP_LEADER").name)
    }
}
