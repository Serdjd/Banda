package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.TakeAttendanceRequestDto
import com.treintaytres.rehearsal.dtos.requests.UpdateAttendanceRequestDto
import com.treintaytres.rehearsal.models.PersonRehearsalId
import com.treintaytres.rehearsal.models.Rehearsal
import com.treintaytres.rehearsal.repository.PersonRehearsalRepository
import com.treintaytres.rehearsal.repository.RehearsalRepository
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.user.models.Role
import jakarta.persistence.EntityNotFoundException
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class PersonRehearsalServiceImpl(
    private val personRehearsalRepository: PersonRehearsalRepository,
    private val rehearsalRepository: RehearsalRepository,
): PersonRehearsalService {

    /**
     * Writes each submitted attendance to that member's own row.
     *
     * The submitted id is the member's person id, never the actor's: marking three members
     * must change exactly those three rows and leave every other row, the actor's included,
     * untouched. A member without a row here was never convoked: the batch is refused whole.
     */
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    @Transactional
    override fun takeAttendance(takeAttendance: TakeAttendanceRequestDto) {

        val rehearsal = rehearsalRepository.findById(takeAttendance.id).orElseThrow { EntityNotFoundException("Rehearsal with id ${takeAttendance.id} not found") }

        requireMarkerOf(rehearsal)

        val submitted = takeAttendance.users.map { entry ->
            entry to PersonRehearsalId().apply {
                personId = entry.id
                rehearsalId = takeAttendance.id
            }
        }

        val rehearsals = personRehearsalRepository
            .findAllById(submitted.map { it.second })
            .associateBy { it.id }

        val notConvoked = submitted.filterNot { rehearsals.containsKey(it.second) }.map { it.first.id }.sorted()
        if (notConvoked.isNotEmpty()) throw EntityNotFoundException("Not convoked to rehearsal ${takeAttendance.id}: person ids ${notConvoked.joinToString(", ")}")

        personRehearsalRepository.saveAll(
            submitted.map { (entry, id) -> rehearsals.getValue(id).apply { attendance = entry.attendance } }
        )
    }

    /** `ADMIN` marks any rehearsal; `GROUP_LEADER` only one that convokes their own section. */
    private fun requireMarkerOf(rehearsal: Rehearsal) {
        val actor = currentUser()
        if (actor.role == Role.ADMIN) return

        val section = actor.personOrNull()?.group?.id
            ?: throw AccessDeniedException("The caller has no member profile")
        if (rehearsal.groups.none { it.id == section }) {
            throw AccessDeniedException("Rehearsal ${rehearsal.id} does not convoke the caller's section")
        }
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
