package com.treintaytres.user.services

import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import org.springframework.stereotype.Service

@Service
class UserServiceImpl (
    private val userRepository: UserRepository
): UserService {

    override fun allUsers(): List<User> {
        return userRepository.findAll().toList()
    }

}