package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.TakeAttendanceRequestDto
import com.treintaytres.rehearsal.dtos.requests.UpdateAttendanceRequestDto
import com.treintaytres.rehearsal.models.UserRehearsalId
import com.treintaytres.rehearsal.repository.UserRehearsalRepository
import com.treintaytres.shared.utils.currentUser
import jakarta.persistence.EntityNotFoundException
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service

@Service
class UserRehearsalServiceImpl(
    private val userRehearsalRepository: UserRehearsalRepository
): UserRehearsalService {

    @PreAuthorize("hasRole('ADMIN')")
    override fun takeAttendance(takeAttendance: TakeAttendanceRequestDto) {

        val currentUserId = currentUser().id

        val ids = takeAttendance.users.map {
            UserRehearsalId().apply {
                userId = currentUserId
                rehearsalId = takeAttendance.id
            }
        }

        val userRehearsals = userRehearsalRepository
            .findAllById(ids)
            .associateBy { it.id }

        val updatedList = takeAttendance.users.mapNotNull {
            val id = UserRehearsalId().apply {
                userId = currentUserId
                rehearsalId = takeAttendance.id
            }

            userRehearsals[id]?.apply { attendance = it.attendance }
        }

        userRehearsalRepository.saveAll(updatedList)
    }

    override fun updateAttendance(updateAttendance: UpdateAttendanceRequestDto) {
        val id = UserRehearsalId().apply {
            userId = currentUser().id
            rehearsalId = updateAttendance.rehearsalId
        }

        val userRehearsal = userRehearsalRepository.findUserRehearsalById(id)
            ?: throw EntityNotFoundException()

        userRehearsal.attendance = updateAttendance.attendance

        userRehearsalRepository.save(userRehearsal)
    }
}