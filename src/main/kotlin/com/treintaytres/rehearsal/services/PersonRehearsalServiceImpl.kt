package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.TakeAttendanceRequestDto
import com.treintaytres.rehearsal.dtos.requests.UpdateAttendanceRequestDto
import com.treintaytres.rehearsal.models.PersonRehearsalId
import com.treintaytres.rehearsal.repository.PersonRehearsalRepository
import com.treintaytres.shared.utils.currentUser
import jakarta.persistence.EntityNotFoundException
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service

@Service
class PersonRehearsalServiceImpl(
    private val personRehearsalRepository: PersonRehearsalRepository
): PersonRehearsalService {

    /**
     * Writes each submitted attendance to that member's own row.
     *
     * The submitted id is the member's person id, never the actor's: marking three members
     * must change exactly those three rows and leave every other row, the actor's included,
     * untouched. Submitting a member who is not part of this rehearsal writes nothing for
     * them.
     */
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    override fun takeAttendance(takeAttendance: TakeAttendanceRequestDto) {

        val submitted = takeAttendance.users.map { entry ->
            entry to PersonRehearsalId().apply {
                personId = entry.id
                rehearsalId = takeAttendance.id
            }
        }

        val rehearsals = personRehearsalRepository
            .findAllById(submitted.map { it.second })
            .associateBy { it.id }

        val updatedList = submitted.mapNotNull { (entry, id) ->
            rehearsals[id]?.apply { attendance = entry.attendance }
        }

        personRehearsalRepository.saveAll(updatedList)
    }

    override fun updateAttendance(updateAttendance: UpdateAttendanceRequestDto) {
        val memberId = currentUser().personOrNull()?.id ?: throw EntityNotFoundException()

        val id = PersonRehearsalId().apply {
            personId = memberId
            rehearsalId = updateAttendance.rehearsalId
        }

        val personRehearsal = personRehearsalRepository.findPersonRehearsalById(id)
            ?: throw EntityNotFoundException()

        personRehearsal.attendance = updateAttendance.attendance

        personRehearsalRepository.save(personRehearsal)
    }
}
