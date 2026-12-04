package com.treintaytres.rehearsal.services

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.rehearsal.dtos.requests.AttendanceMarkRequestDto
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.models.PersonRehearsalId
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
     * untouched. A member who was not convoked has no row, and none is created for them: the
     * submission is rejected naming them, because a rehearsal's convocation is not something
     * a marking request may extend.
     *
     * Every check runs before the first write, so a rejected batch leaves the rehearsal
     * exactly as it found it.
     */
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    @Transactional
    override fun takeAttendance(rehearsalId: Long, attendance: List<AttendanceMarkRequestDto>) {

        requireMarkerOf(rehearsalId)

        if (attendance.isEmpty()) throw InvalidRequestException("No attendance was submitted")

        // An organiser records reality: whether a member confirmed or denied is the member's
        // own answer, not something to write on their behalf.
        val rejected = attendance.map { it.attendance }.filterNot { it in ORGANISER_RECORD }.distinct()
        if (rejected.isNotEmpty()) {
            throw InvalidRequestException(
                "Only ${ORGANISER_RECORD.joinToString(" and ") { it.name }} may be recorded; " +
                    "received ${rejected.joinToString(", ") { it.name }}"
            )
        }

        // Contradictory input (the same member twice with different outcomes) is reported
        // instead of resolved arbitrarily by whichever entry happens to be saved last.
        val repeated = attendance.groupingBy { it.personId }.eachCount().filterValues { it > 1 }.keys
        if (repeated.isNotEmpty()) {
            val label = if (repeated.size == 1) "id" else "ids"
            throw InvalidRequestException("Person $label ${repeated.sorted().joinToString(", ")} submitted more than once")
        }

        val rows = personRehearsalRepository
            .findAllById(
                attendance.map { entry ->
                    PersonRehearsalId().also {
                        it.personId = entry.personId
                        it.rehearsalId = rehearsalId
                    }
                }
            )
            .associateBy { it.id.personId }

        val notConvoked = attendance.map { it.personId }.filterNot { it in rows }
        if (notConvoked.isNotEmpty()) throw InvalidRequestException(notConvokedMessage(rehearsalId, notConvoked))

        personRehearsalRepository.saveAll(
            attendance.map { entry ->
                rows.getValue(entry.personId).apply { this.attendance = entry.attendance }
            }
        )
    }

    /**
     * A member's own answer: `CONFIRMED` or `DENIED`, on their own row only.
     *
     * `ATTENDED` and `MISSES` are refused here because they are the organiser's record of
     * what actually happened; a member claiming one would be answering a question that is
     * not theirs. A caller with no person has no row to answer for, and a rehearsal the
     * caller was not convoked to has no row either: one is a rejected request, the other is
     * an absent resource.
     *
     * A row that already carries `ATTENDED` or `MISSES` is answered no: once the organiser has
     * recorded what happened, that is a fact about the past and a member's answer must not
     * erase it. Answering over the member's own earlier `CONFIRMED` or `DENIED` is the same
     * question being answered again, and stays allowed. Nothing is written before every check
     * passes, so a refused answer leaves the stored attendance as it was.
     */
    @Transactional
    override fun respond(rehearsalId: Long, attendance: Attendance) {

        if (attendance !in MEMBER_RESPONSE) {
            throw InvalidRequestException(
                "A member may only answer ${MEMBER_RESPONSE.joinToString(" or ") { it.name }}; " +
                    "${attendance.name} is the organiser's record of what happened"
            )
        }

        val person = currentUser().personOrNull()
            ?: throw InvalidRequestException(
                "The authenticated user has no linked person, so there is no attendance to answer for"
            )

        val row = personRehearsalRepository.findPersonRehearsalById(
            PersonRehearsalId().also {
                it.personId = person.id
                it.rehearsalId = rehearsalId
            }
        ) ?: throw EntityNotFoundException("Person ${person.id} is not convoked to rehearsal $rehearsalId")

        // `ATTENDED`/`MISSES` are not a state a member may move the row out of: the organiser
        // recorded reality, and an answer given afterwards cannot un-record it.
        if (row.attendance in ORGANISER_RECORD) {
            throw InvalidRequestException(
                "Attendance for person ${person.id} in rehearsal $rehearsalId is already recorded as " +
                    "${row.attendance.name}, and a member's answer cannot overwrite the organiser's record"
            )
        }

        // `register_at` keeps whatever the row already carries: answering a rehearsal is not
        // a new registration, and this task does not decide its semantics.
        row.attendance = attendance

        personRehearsalRepository.save(row)
    }

    /**
     * `ADMIN` marks any rehearsal; `GROUP_LEADER` only one that convokes their own section, so a
     * leader from one section cannot change another section's attendance.
     */
    private fun requireMarkerOf(rehearsalId: Long) {
        val rehearsal = rehearsalRepository.findById(rehearsalId)
            .orElseThrow { EntityNotFoundException("Rehearsal with id $rehearsalId not found") }

        val actor = currentUser()
        if (actor.role == Role.ADMIN) return

        val section = actor.personOrNull()?.group?.id
            ?: throw AccessDeniedException("The caller has no member profile")
        if (rehearsal.groups.none { it.id == section }) {
            throw AccessDeniedException("Rehearsal $rehearsalId does not convoke the caller's section")
        }
    }

    /**
     * Names everyone who has no row: a batch that silently skipped them would report success
     * for members it never marked.
     */
    private fun notConvokedMessage(rehearsalId: Long, personIds: List<Long>): String {
        val distinct = personIds.distinct().sorted().joinToString(", ")
        return if (personIds.distinct().size == 1) {
            "Person $distinct is not convoked to rehearsal $rehearsalId"
        } else {
            "Persons $distinct are not convoked to rehearsal $rehearsalId"
        }
    }

    private companion object {
        val ORGANISER_RECORD = setOf(Attendance.ATTENDED, Attendance.MISSES)
        val MEMBER_RESPONSE = setOf(Attendance.CONFIRMED, Attendance.DENIED)
    }
}
