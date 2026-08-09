package com.treintaytres.user.controllers

import com.treintaytres.user.models.User
import com.treintaytres.user.services.UserService
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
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
    fun authenticatedUser(): ResponseEntity<User> {
        val authentication = SecurityContextHolder.getContext().authentication

        val currentUser = authentication?.principal as User

        return ResponseEntity(currentUser, HttpStatus.OK)
    }

    @GetMapping("/")
    fun allUsers(): ResponseEntity<List<User>> {
        val users = userService.allUsers()

        return ResponseEntity(users, HttpStatus.OK)
    }

}