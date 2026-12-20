package com.treintaytres.user.controllers

import com.treintaytres.user.dtos.UserProfileResponse
import com.treintaytres.user.models.User
import com.treintaytres.user.services.UserService
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController(value = "users")
@RequestMapping("/users")
class UserController(
    private val userService: UserService
) {

    @GetMapping("/me")
    fun authenticatedUser(): ResponseEntity<UserProfileResponse> {
        val authentication = SecurityContextHolder.getContext().authentication
        val currentUser = authentication?.principal as? User
            ?: throw IllegalStateException("Authenticated principal is not a user")
        val userId = currentUser.id ?: throw IllegalStateException("Authenticated user has no identifier")
        val profile = userService.profile(userId)
        return ResponseEntity(profile, HttpStatus.OK)
    }

    /**
     * Every login as the staff list reads it: the same shape as `GET /users/me`.
     *
     * It used to answer the `User` entities, and that list failed on every request: `person` is
     * a lazy `lateinit` nobody initialises for an account with no linked person, and the entity
     * graph nests `person` and `Person.user` forever.
     */
    @GetMapping("/")
    @PreAuthorize("hasRole('ADMIN')")
    fun allUsers(): ResponseEntity<List<UserProfileResponse>> {
        val users = userService.allUsers()

        return ResponseEntity(users, HttpStatus.OK)
    }

}
