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

    @Transactional(readOnly = true)
    override fun allUsers(): List<UserProfileResponse> =
        userRepository.findAllWithPerson().map { it.toProfile() }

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
        return user.toProfile()
    }

    /**
     * One login as the client reads it.
     *
     * `name` falls back to the email for an account nobody linked to a person yet: that account
     * exists, and answering no name at all would make the staff list show a blank row.
     */
    private fun User.toProfile(): UserProfileResponse {
        val person = personOrNull()
        return UserProfileResponse(
            id = id ?: throw IllegalStateException("User has no identifier"),
            name = person?.fullName?.takeIf(String::isNotBlank) ?: email.orEmpty(),
            email = email ?: throw IllegalStateException("User $id has no email"),
            role = role,
            active = active,
            personId = person?.id,
            groupId = person?.group?.id
        )
    }

}
