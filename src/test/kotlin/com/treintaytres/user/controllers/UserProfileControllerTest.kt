package com.treintaytres.user.controllers

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.user.dtos.UserProfileResponse
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import com.treintaytres.user.services.UserService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder

/**
 * The profile answers who is calling: the login, the person behind it and that person's section
 * (S12). It never answers the password hash.
 */
class UserProfileControllerTest {
    @Test
    fun `authenticated profile response carries the role, the person and the section`() {
        val person = Person().apply {
            id = 5L
            fullName = "Example Musician"
            group = Group().apply { id = 41L }
        }
        val user = User().apply {
            id = 12L
            email = "person@example.test"
            pass = "private-hash"
            role = Role.MUSICIAN
            this.person = person
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
        try {
            val service = Mockito.mock(UserService::class.java)
            Mockito.`when`(service.profile(12L)).thenReturn(
                UserProfileResponse(12L, "Example Musician", "person@example.test", Role.MUSICIAN, 5L, 41L)
            )
            val response = UserController(service).authenticatedUser()
            val mapper = jacksonObjectMapper()
            val json = mapper.valueToTree<com.fasterxml.jackson.databind.JsonNode>(response.body)

            assertEquals(12L, response.body!!.id)
            assertEquals("Example Musician", response.body!!.name)
            assertEquals("person@example.test", response.body!!.email)
            assertEquals(Role.MUSICIAN, response.body!!.role)
            assertEquals(5L, response.body!!.personId)
            assertEquals(41L, response.body!!.groupId)
            assertEquals("MUSICIAN", json.get("role").asText(), "the role is answered by name, as it is stored")
            assertFalse(json.has("password"))
            assertFalse(json.has("pass"), "the hash must never reach the client")
            Mockito.verify(service).profile(12L)
        } finally {
            SecurityContextHolder.clearContext()
        }
    }
}
