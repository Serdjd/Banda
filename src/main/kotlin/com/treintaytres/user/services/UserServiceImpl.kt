package com.treintaytres.user.services

import com.treintaytres.user.dtos.UserProfileResponse
import com.treintaytres.user.models.User
import com.treintaytres.user.repositories.UserRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class UserServiceImpl (
    private val userRepository: UserRepository
): UserService {

    override fun allUsers(): List<User> {
        return userRepository.findAll().toList()
    }

    @Transactional(readOnly = true)
    override fun profile(userId: Long): UserProfileResponse {
        val user = userRepository.findByIdWithPerson(userId)
            ?: throw EntityNotFoundException("User with id $userId not found")
        return UserProfileResponse(
            id = user.id ?: throw IllegalStateException("User with id $userId has no identifier"),
            name = user.personOrNull()?.fullName?.takeIf(String::isNotBlank) ?: user.email.orEmpty(),
            email = user.email ?: throw IllegalStateException("User with id $userId has no email")
        )
    }

}
