package com.treintaytres.user.controllers

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.user.dtos.UserProfileResponse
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

class UserProfileControllerTest {
    @Test
    fun `authenticated profile response contains only id name and email`() {
        val person = Person().apply { id = 5L; fullName = "Example Musician" }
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
                UserProfileResponse(12L, "Example Musician", "person@example.test")
            )
            val response = UserController(service).authenticatedUser()
            val mapper = jacksonObjectMapper()
            val json = mapper.valueToTree<com.fasterxml.jackson.databind.JsonNode>(response.body)

            assertEquals(12L, response.body!!.id)
            assertEquals("Example Musician", response.body!!.name)
            assertEquals("person@example.test", response.body!!.email)
            assertFalse(json.has("password"))
            assertFalse(json.has("role"))
            Mockito.verify(service).profile(12L)
        } finally {
            SecurityContextHolder.clearContext()
        }
    }
}
