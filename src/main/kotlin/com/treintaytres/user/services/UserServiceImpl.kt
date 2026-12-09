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

    /**
     * The caller's own profile, including the three facts the sheet decides with: the role, the
     * linked person and that person's section.
     *
     * A login without a linked person answers `personId: null` and `groupId: null`; the account
     * exists before the person registers, so that is a valid state and not an error.
     */
    @Transactional(readOnly = true)
    override fun profile(userId: Long): UserProfileResponse {
        val user = userRepository.findByIdWithPerson(userId)
            ?: throw EntityNotFoundException("User with id $userId not found")
        val person = user.personOrNull()
        return UserProfileResponse(
            id = user.id ?: throw IllegalStateException("User with id $userId has no identifier"),
            name = person?.fullName?.takeIf(String::isNotBlank) ?: user.email.orEmpty(),
            email = user.email ?: throw IllegalStateException("User with id $userId has no email"),
            role = user.role,
            personId = person?.id,
            groupId = person?.group?.id
        )
    }

}
