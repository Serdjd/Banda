package com.treintaytres.user.services

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.models.MemberResponse
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.user.dtos.MemberAttendanceYearResponse
import com.treintaytres.user.dtos.MemberProfileInstrumentResponse
import com.treintaytres.user.dtos.MemberProfileResponse
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.repositories.MemberAttendanceRepository
import com.treintaytres.user.repositories.PlayedInstrumentTypeRepository
import com.treintaytres.user.repositories.UserRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.ZoneId

/**
 * The member profile aggregate and who may read it (S8).
 *
 * Visibility is decided here, in one place for both routes, and in this order: the caller is
 * resolved first and measured against the id the request names — the member themselves, an
 * `ADMIN` and a `GROUP_LEADER` may read, and every other caller is refused before the member
 * is looked up. Only then is the member resolved. That order is the contract: the refusal does
 * not depend on the id existing, so the status cannot be read as an answer to whether it does.
 * Answering 404 to a caller who may not read anybody would turn the profile route into an
 * existence oracle.
 */
@Service
class MemberProfileService(
    private val personRepository: PersonRepository,
    private val userRepository: UserRepository,
    private val memberAttendanceRepository: MemberAttendanceRepository,
    private val playedInstrumentTypeRepository: PlayedInstrumentTypeRepository,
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
     *
     * The authorization is decided before the lookup, so a caller who may not read this
     * member is refused without the id being touched: the same 403 answers an id that exists
     * and one that does not.
     */
    @Transactional(readOnly = true)
    fun profileOf(personId: Long): MemberProfileResponse {
        val caller = currentUser()
        val isSelf = caller.personOrNull()?.id == personId
        if (!isSelf && !caller.isAdmin() && caller.role != Role.GROUP_LEADER) {
            throw AccessDeniedException("You are not allowed to see the profile of member $personId")
        }

        val person = personRepository.findById(personId)
            .orElseThrow { EntityNotFoundException("Member with id $personId not found") }

        return MemberProfileResponse(
            id = person.id,
            fullName = person.fullName,
            photoPath = person.photoUrl,
            email = person.user?.email,
            section = person.group.name,
            playedInstruments = instrumentsOf(person),
            attendance = statisticsOf(person.id),
        )
    }

    /**
     * Replaces the caller's own name, phone and email (S2).
     *
     * The member is resolved from the authenticated user, never from an id in the path, and
     * the answer is the profile the caller now has, in the same shape the read routes use.
     * Every rule is validated before anything is assigned, so a refused request leaves the
     * stored person and account exactly as they were.
     *
     * The phone is compared by its digits, the way registration compares it, and the member's
     * own row is excluded: keeping their number — even with different spacing — is not a
     * duplicate of themselves. The email keeps the same basic shape the client checks and must
     * not belong to another account. The access token names the caller's email, but refresh
     * tokens are bound to the user id, so changing the email does not end the session: the next
     * rotation issues a token whose subject is the new address.
     */
    @Transactional
    fun updateOwnProfile(fullName: String, phone: String, email: String): MemberProfileResponse {
        val personId = currentUser().personOrNull()?.id
            ?: throw EntityNotFoundException(
                "The authenticated user has no member profile, so there is no profile to update"
            )

        val person = personRepository.findById(personId)
            .orElseThrow { EntityNotFoundException("Member with id $personId not found") }
        val user = userRepository.findByPersonId(personId)
            ?: throw EntityNotFoundException("Member with id $personId has no user account")

        val normalizedName = fullName.trim()
        if (normalizedName.isBlank()) {
            throw InvalidRequestException("Person name must not be blank")
        }

        val normalizedPhone = phone.trim()
        if (normalizedPhone.isBlank()) {
            throw InvalidRequestException("Person phone must not be blank")
        }
        if (normalizedPhone.length > 12) {
            throw InvalidRequestException("Person phone must not exceed 12 characters")
        }
        val phoneTaken = personRepository.findByPhoneDigits(normalizedPhone.filter(Char::isDigit))
            .any { it.id != person.id }
        if (phoneTaken) {
            throw InvalidRequestException("Person phone $normalizedPhone is already used by another member")
        }

        val normalizedEmail = email.trim()
        if (!EMAIL_PATTERN.matches(normalizedEmail)) {
            throw InvalidRequestException("The email $normalizedEmail is not a valid email address")
        }
        val emailOwner = userRepository.findByEmail(normalizedEmail)
        if (emailOwner != null && emailOwner.id != user.id) {
            throw InvalidRequestException("An account with email $normalizedEmail already exists")
        }

        person.fullName = normalizedName
        person.phone = normalizedPhone
        user.email = normalizedEmail
        userRepository.save(user)
        personRepository.saveAndFlush(person)

        return profileOf(person.id)
    }

    /**
     * Names the caller's own primary instrument, or clears it with `null` (S10).
     *
     * The check the column cannot make lives here: the column stores one instrument id, but
     * "one of the instruments this member plays" is a pair that only the join table knows, so
     * an instrument the member does not play is refused as a client error instead of being
     * stored and left for the profile to flag something it does not list. An instrument id
     * that does not exist at all is refused the same way: from the member's side it is simply
     * not one of theirs, and answering 404 would confirm whether the id exists in the
     * catalogue.
     *
     * `null` is always allowed. "No primary" is an answer, and the column's NULL is the only
     * thing that says it; `V5` seeds a primary for the members who already played an
     * instrument, but it does not make one mandatory.
     *
     * Nothing is assigned before the check passes, so a refused request leaves the stored value
     * exactly as it was. The answer is the profile the caller now has, in the same shape the
     * read routes use, so the client never has to guess what was stored.
     */
    @Transactional
    fun setOwnPrimaryInstrument(playedInstrumentTypeId: Long?): MemberProfileResponse {
        val personId = currentUser().personOrNull()?.id
            ?: throw EntityNotFoundException(
                "The authenticated user has no member profile, so there is no primary instrument to set"
            )

        val person = personRepository.findById(personId)
            .orElseThrow { EntityNotFoundException("Member with id $personId not found") }

        person.primaryPlayedInstrumentType = playedInstrumentTypeId?.let { instrumentId ->
            person.playedInstrumentTypes.firstOrNull { it.id == instrumentId }
                ?: throw InvalidRequestException(
                    "Instrument $instrumentId is not one of the instruments the member plays, " +
                        "so it cannot be their primary instrument"
                )
        }

        personRepository.saveAndFlush(person)

        return profileOf(person.id)
    }

    /**
     * Replaces the whole set of instruments the caller plays, and names which of them is
     * primary (S2).
     *
     * Unlike [setOwnPrimaryInstrument], which only picks among the instruments already stored,
     * this route states the set: the join table is replaced and the primary column is written
     * in the same transaction, so the pair the schema cannot express on its own — a primary
     * that is one of the instruments the member plays — holds after every accepted request.
     *
     * All validation runs before anything is assigned. A non-empty set always ends with a
     * primary, never NULL: `primaryPlayedInstrumentTypeId` being absent is not a request to
     * clear it, it is a request to keep the member's current primary when it is still in the
     * new set, and otherwise to fall back to the lowest id of the set — the same stable,
     * reproducible rule `V5` used when it backfilled the column. Explicitly naming a primary
     * that is not in the requested set is refused as a client error instead of being stored
     * and left for the profile to flag an instrument it does not list.
     *
     * Every instrument id must exist and be active: an id that does not exist and a retired
     * catalogue entry are refused the same way, and the message names the offending ids so the
     * client can fix the request without guessing which one failed. Answering 404 for an
     * unknown id would confirm whether it exists in the catalogue.
     *
     * A refused request leaves the stored set and the stored primary exactly as they were,
     * because nothing is assigned until every check has passed. The answer is the profile the
     * caller now has, in the same shape the read routes use, so the client never has to guess
     * what was stored.
     */
    @Transactional
    fun setOwnPlayedInstruments(
        playedInstrumentTypeIds: List<Long>?,
        primaryPlayedInstrumentTypeId: Long?,
    ): MemberProfileResponse {
        val personId = currentUser().personOrNull()?.id
            ?: throw EntityNotFoundException(
                "The authenticated user has no member profile, so there is no set of played instruments to update"
            )

        // A repeated id names one instrument, not two: dedupe first so the emptiness check below
        // answers the set a person would write, not the list the client typed.
        val requestedIds = playedInstrumentTypeIds.orEmpty().distinct()
        if (requestedIds.isEmpty()) {
            throw InvalidRequestException(
                "The request must name at least one played instrument type"
            )
        }

        val types = playedInstrumentTypeRepository.findAllById(requestedIds)
        val activeIds = types.filter { it.active }.map { it.id }.toSet()
        val refusedIds = requestedIds.filter { it !in activeIds }.sorted()
        if (refusedIds.isNotEmpty()) {
            throw InvalidRequestException(
                "Played instrument types do not exist or are not active: ${refusedIds.joinToString(", ")}"
            )
        }

        val person = personRepository.findById(personId)
            .orElseThrow { EntityNotFoundException("Member with id $personId not found") }

        val primaryType = if (primaryPlayedInstrumentTypeId != null) {
            if (primaryPlayedInstrumentTypeId !in requestedIds) {
                throw InvalidRequestException(
                    "Instrument $primaryPlayedInstrumentTypeId is not one of the requested instruments, " +
                        "so it cannot be their primary instrument"
                )
            }
            types.first { it.id == primaryPlayedInstrumentTypeId }
        } else {
            val currentPrimaryId = person.primaryPlayedInstrumentType?.id
            types.firstOrNull { it.id == currentPrimaryId } ?: types.minByOrNull { it.id }
        }

        person.playedInstrumentTypes = types.toMutableSet()
        person.primaryPlayedInstrumentType = primaryType
        personRepository.saveAndFlush(person)

        return profileOf(person.id)
    }

    /**
     * The instruments the member plays, each with the flag the client renders (S10).
     *
     * Sorted by name and not by primary, so the list does not reorder itself when the member
     * changes their primary. The flag is computed by comparing with the one instrument the
     * column names, so "exactly one primary" follows from the column being scalar rather than
     * from anything counted here. A primary the member no longer plays is not listed, because
     * this list is what the member plays: this route cannot create that pair, and a row that
     * already holds one flags nothing rather than flagging an instrument that is not there.
     */
    private fun instrumentsOf(person: Person): List<MemberProfileInstrumentResponse> {
        val primaryId = person.primaryPlayedInstrumentType?.id

        return person.playedInstrumentTypes
            .map { MemberProfileInstrumentResponse(id = it.id, name = it.name, primary = it.id == primaryId) }
            .sortedBy { it.name }
    }

    /**
     * The member's attendance, one entry per year they were convoked, newest first.
     *
     * A year with no convocation never appears: filling the gaps would state that the member
     * was convoked zero times, which is a claim nobody made. The year comes from the
     * rehearsal's date read in [CALENDAR_ZONE] — see the constant for why the zone is named
     * and not taken from the JVM.
     *
     * The two facts are counted apart, each over the whole year: `response` splits the rows into
     * confirmed, denied and unanswered, `attendance` splits them into attended, missed and
     * unmarked, and `confirmedButMissed` counts the rows where the two disagree in the way the
     * owner cares about.
     */
    private fun statisticsOf(personId: Long): List<MemberAttendanceYearResponse> =
        memberAttendanceRepository.findAttendanceByPersonId(personId)
            .groupBy { it.date.atZone(CALENDAR_ZONE).year }
            .map { (year, rows) ->
                MemberAttendanceYearResponse(
                    year = year,
                    convoked = rows.size,
                    confirmed = rows.count { it.response == MemberResponse.CONFIRMED.name },
                    denied = rows.count { it.response == MemberResponse.DENIED.name },
                    attended = rows.count { it.attendance == Attendance.ATTENDED.name },
                    missed = rows.count { it.attendance == Attendance.MISSES.name },
                    noAnswer = rows.count { it.response == MemberResponse.INVITED.name },
                    unmarked = rows.count { it.attendance == Attendance.PENDING.name },
                    confirmedButMissed = rows.count {
                        it.response == MemberResponse.CONFIRMED.name && it.attendance == Attendance.MISSES.name
                    },
                )
            }
            .sortedByDescending { it.year }

    private companion object {
        /**
         * The basic address shape the client also checks: a non-empty local part and domain
         * separated by a dot, with no whitespace and exactly one `@` between them.
         */
        val EMAIL_PATTERN = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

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
