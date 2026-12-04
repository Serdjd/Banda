package com.treintaytres.user.services

import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.user.dtos.MemberAttendanceYearResponse
import com.treintaytres.user.dtos.MemberProfileResponse
import com.treintaytres.user.models.Role
import com.treintaytres.user.repositories.MemberAttendanceRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.ZoneId

/**
 * The member profile aggregate and who may read it (S8).
 *
 * Visibility is decided here, in one place for both routes, and in this order: the member
 * must exist first, so an id that does not exist is a 404 for everybody — a caller who is
 * refused cannot learn from the answer whether the id belongs to somebody. Only then is the
 * caller measured against the target: the member themselves, an `ADMIN` and a `GROUP_LEADER`
 * may read, and every other caller is refused.
 */
@Service
class MemberProfileService(
    private val personRepository: PersonRepository,
    private val memberAttendanceRepository: MemberAttendanceRepository,
) {

    /**
     * The caller's own profile.
     *
     * A caller with no linked person has no profile to show, and that is a client error and
     * not a server fault: answering 500 for it would report a broken server where the truth
     * is that this login has no member attached. `ADMIN` does not get an exemption — an
     * administrator reads other profiles by id, which is the route that names a member.
     */
    @Transactional(readOnly = true)
    fun ownProfile(): MemberProfileResponse {
        val personId = currentUser().personOrNull()?.id
            ?: throw EntityNotFoundException(
                "The authenticated user has no member profile, so there is no profile to show"
            )

        return profileOf(personId)
    }

    /**
     * Any member's profile, as far as the caller is allowed to see it.
     */
    @Transactional(readOnly = true)
    fun profileOf(personId: Long): MemberProfileResponse {
        val person = personRepository.findById(personId)
            .orElseThrow { EntityNotFoundException("Member with id $personId not found") }

        val caller = currentUser()
        val isSelf = caller.personOrNull()?.id == person.id
        if (!isSelf && !caller.isAdmin() && caller.role != Role.GROUP_LEADER) {
            throw AccessDeniedException("You are not allowed to see the profile of member $personId")
        }

        return MemberProfileResponse(
            id = person.id,
            fullName = person.fullName,
            photoUrl = person.photoUrl,
            section = person.group.name,
            playedInstruments = person.playedInstrumentTypes.map { it.name }.sorted(),
            attendance = statisticsOf(person.id),
        )
    }

    /**
     * The member's attendance, one entry per year they were convoked, newest first.
     *
     * A year with no convocation never appears: filling the gaps would state that the member
     * was convoked zero times, which is a claim nobody made. The year comes from the
     * rehearsal's date read in [CALENDAR_ZONE] — see the constant for why the zone is named
     * and not taken from the JVM.
     */
    private fun statisticsOf(personId: Long): List<MemberAttendanceYearResponse> =
        memberAttendanceRepository.findAttendanceByPersonId(personId)
            .groupBy { it.date.atZone(CALENDAR_ZONE).year }
            .map { (year, rows) ->
                MemberAttendanceYearResponse(
                    year = year,
                    convoked = rows.size,
                    confirmed = rows.count { it.attendance == Attendance.CONFIRMED.name },
                    denied = rows.count { it.attendance == Attendance.DENIED.name },
                    attended = rows.count { it.attendance == Attendance.ATTENDED.name },
                    missed = rows.count { it.attendance == Attendance.MISSES.name },
                )
            }
            .sortedByDescending { it.year }

    private companion object {
        /**
         * The calendar a rehearsal's year is read in.
         *
         * `ensayo.date` is stored as `timestamp with time zone`, so an instant has no year
         * of its own: 23:30 UTC on 31 December is 00:30 on 1 January in Spain, and the
         * member who played that night counts it as the new year. Deriving it in the JVM's
         * default zone, or in the database session's, would make the answer depend on where
         * the process happens to run; this one constant is the single place the band's
         * calendar is stated.
         */
        val CALENDAR_ZONE: ZoneId = ZoneId.of("Europe/Madrid")
    }
}
