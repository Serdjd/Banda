package com.treintaytres.rehearsal.services

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.responses.PersonRehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalLocationResponse
import com.treintaytres.rehearsal.dtos.responses.RehearsalPersonResponse
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalUpdateResponseDto
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.models.MemberResponse
import com.treintaytres.rehearsal.models.PersonRehearsal
import com.treintaytres.rehearsal.models.PersonRehearsalId
import com.treintaytres.rehearsal.models.Rehearsal
import com.treintaytres.rehearsal.models.RehearsalLocation
import com.treintaytres.rehearsal.models.State
import com.treintaytres.rehearsal.repository.PersonRehearsalRepository
import com.treintaytres.rehearsal.repository.RehearsalListingRow
import com.treintaytres.rehearsal.repository.RehearsalLocationRepository
import com.treintaytres.rehearsal.repository.RehearsalMarkCount
import com.treintaytres.rehearsal.repository.RehearsalRepository
import com.treintaytres.shared.service.MailService
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.Role
import com.treintaytres.user.repositories.GroupRepository
import jakarta.persistence.EntityNotFoundException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class RehearsalServiceImpl(
    private val rehearsalRepository: RehearsalRepository,
    private val personRehearsalRepository: PersonRehearsalRepository,
    private val personRepository: PersonRepository,
    private val groupRepository: GroupRepository,
    private val rehearsalLocationRepository: RehearsalLocationRepository,
    private val mailService: MailService,
) : RehearsalService {

    @Transactional
    override fun save(rehearsalRequestDto: RehearsalRequestDto): RehearsalResponseDto {

        rehearsalRequestDto.let {
            val end = it.date.plusSeconds(it.duration.toSecondOfDay().toLong())

            val res = rehearsalRepository.areRehearsalAtInterval(
                it.date,
                end
            )

            // A taken slot is invalid input, not a server fault: the client has to be able to tell
            // it apart from a real failure and name the reason from `detail`.
            if (res) throw InvalidRequestException(OVERLAP_MESSAGE)
        }

        val user = currentUser()

        val sections = convokedGroups(rehearsalRequestDto.groupIds)
        val venue = venueOf(rehearsalRequestDto.locationId)

        val rehearsal =  rehearsalRepository.save<Rehearsal>(
            Rehearsal().apply {
                title = rehearsalRequestDto.title
                comment = rehearsalRequestDto.comment
                date = rehearsalRequestDto.date
                initialDuration = rehearsalRequestDto.duration
                location = venue
                createdBy = user
                this.groups = sections.toMutableSet()
            }
        )

        // Convocation is by section: every person of the chosen sections is invited, and the
        // invited ids are person ids, because attendance is recorded per member, not per login.
        val attendances = personRehearsalRepository.saveAll(
            membersOf(sections).map { member ->
                PersonRehearsal().apply {
                    this.person = member
                    this.rehearsal = rehearsal
                    this.id = PersonRehearsalId().apply {
                        personId = member.id
                        rehearsalId = rehearsal.id
                    }
                }
            }
        )

        // A person without a login has nobody to notify, so those members are skipped.
        val emails = attendances.mapNotNull { it.person.user?.email }

        CoroutineScope(Dispatchers.Default).launch {
            mailService.massiveSend(emails, "", "")
        }

        return rehearsalResponse(rehearsal, attendances)
    }

    /**
     * Deletes the rehearsal and every attendance row it owns.
     *
     * The rows cannot be reached through `Rehearsal.attendances`: creation writes them through
     * the repository, so in the persistence context that created the rehearsal that collection
     * is an initialized empty set while the rows are already in the database. Marking the
     * rehearsal deleted with those rows still managed makes Hibernate's pre-flush
     * transient-reference check reject the flush, because a managed `PersonRehearsal` then
     * points at a deleted `Rehearsal` across a foreign key that does not cascade in the
     * database. Removing the rows first, as entities, fixes the order: they leave the context
     * before the rehearsal does, and the result is the same whether the rehearsal was created
     * here, loaded here or created by a previous context.
     */
    @Transactional
    override fun delete(id: Long) {

        val rehearsal = rehearsalRepository.findById(id).orElseThrow { rehearsalNotFound(id) }

        personRehearsalRepository.deleteAll(personRehearsalRepository.findAllByRehearsalId(id))

        rehearsalRepository.delete(rehearsal)
    }

    /**
     * The month, as one read.
     *
     * An `ADMIN` and a `GROUP_LEADER` read every rehearsal — a leader whose own section was not
     * convoked still has to run the sheet, and no information is protected by the old
     * caller-scoped filter: any authenticated user can already read any rehearsal's detail and
     * members. A `MUSICIAN` reads only the rehearsals their person is convoked to.
     *
     * The counts are always the rehearsal's, never the caller's, and they are read for the whole
     * listing in one grouped query: the client draws the month in a single request and asks no
     * detail read per row.
     *
     * An `ADMIN` reads the month whether or not their login is linked to a person: the role is
     * what lets them run the band, and an account created before anybody linked it is still an
     * administrator. Every other role needs the person, because that is what convokes them and
     * what `takeAttendance` checks; without one they are convoked to nothing.
     */
    @Transactional(readOnly = true)
    override fun list(): List<PersonRehearsalResponseDto> {
        val user = currentUser()
        val person = user.personOrNull()

        val own = person
            ?.let { personRehearsalRepository.findRehearsalRowsByPersonId(it.id).associateBy { row -> row.id } }
            ?: emptyMap()

        // Ordered by date so two identical reads answer the same order: the client draws a month
        // and an unstable order makes the sheet jump between renders.
        val month = { rehearsalRepository.findAll(Sort.by(Sort.Direction.ASC, "date")) }

        val rows = when {
            user.role == Role.ADMIN -> month().map { it.toListingRow(own[it.id]) }
            person == null -> emptyList()
            user.role == Role.GROUP_LEADER -> month().map { it.toListingRow(own[it.id]) }
            else -> own.values.toList()
        }

        val counts = countMarksOf(rows.map { it.id })

        return rows.map { row ->
            val count = counts[row.id]
            PersonRehearsalResponseDto(
                id = row.id,
                title = row.title,
                date = row.date,
                state = row.state,
                response = row.response,
                attendance = row.attendance,
                convoked = count?.convoked?.toInt() ?: 0,
                marked = count?.marked?.toInt() ?: 0,
                attendanceRecorded = (count?.marked ?: 0L) > 0
            )
        }
    }

    private fun countMarksOf(rehearsalIds: Collection<Long>): Map<Long, RehearsalMarkCount> =
        if (rehearsalIds.isEmpty()) emptyMap()
        else personRehearsalRepository.countMarksByRehearsalIds(rehearsalIds).associateBy { it.rehearsalId }

    /**
     * One rehearsal of the whole month, from the organiser's point of view.
     *
     * The caller's own row is used when they have one; otherwise the two fields are `null`,
     * because "no row" is not an answer and not a mark, and the counts — not those two fields —
     * are what an organiser reads a rehearsal they are not convoked to for.
     */
    private fun Rehearsal.toListingRow(mine: RehearsalListingRow?) = RehearsalListingRow(
        id = id!!,
        title = title,
        date = date,
        state = state.name,
        response = mine?.response,
        attendance = mine?.attendance
    )

    /**
     * One rehearsal in full, for any authenticated reader.
     *
     * `musicians` is read from `person_ensayo`, so the organiser reopening the sheet sees every
     * convoked person's own answer and their own mark instead of their own row.
     */
    @Transactional(readOnly = true)
    override fun detail(id: Long): RehearsalResponseDto {
        val rehearsal = rehearsalRepository.findById(id).orElseThrow { rehearsalNotFound(id) }

        return rehearsalResponse(rehearsal)
    }

    /**
     * Replaces the editable fields and reconciles the convocation.
     *
     * The submitted sections are the whole convocation afterwards: a person who is still reachable
     * keeps their row *and* their attendance, a person who is no longer reachable loses the row
     * (and with it the mark, which is the owner's decision), and a newcomer starts in `INVITED`.
     * `state` and `createdBy` are preserved, and nobody is notified: an edit is a correction, not
     * a new invitation.
     *
     * Every check runs before the first write, and the recount is computed from the sets that
     * were actually written, so a client cannot be told about a change that did not happen.
     */
    @Transactional
    override fun update(id: Long, rehearsalRequestDto: RehearsalRequestDto): RehearsalUpdateResponseDto {
        val rehearsal = rehearsalRepository.findById(id).orElseThrow { rehearsalNotFound(id) }

        val end = rehearsalRequestDto.date.plusSeconds(rehearsalRequestDto.duration.toSecondOfDay().toLong())
        // The rehearsal being edited occupies its own slot, so it must not count as a conflict
        // with itself; every other rehearsal still does.
        if (rehearsalRepository.areRehearsalAtIntervalExcluding(id, rehearsalRequestDto.date, end)) {
            throw InvalidRequestException(OVERLAP_MESSAGE)
        }

        val sections = convokedGroups(rehearsalRequestDto.groupIds)
        val venue = venueOf(rehearsalRequestDto.locationId)

        rehearsal.title = rehearsalRequestDto.title
        rehearsal.comment = rehearsalRequestDto.comment
        rehearsal.date = rehearsalRequestDto.date
        rehearsal.initialDuration = rehearsalRequestDto.duration
        rehearsal.location = venue
        rehearsal.groups.clear()
        rehearsal.groups.addAll(sections)

        val convoked = membersOf(sections)
        val convokedIds = convoked.map { it.id }.toSet()
        val current = personRehearsalRepository.findAllByRehearsalId(id).associateBy { it.person.id }

        val leaving = current.values.filter { it.person.id !in convokedIds }
        val newcomers = convoked.filter { it.id !in current }

        personRehearsalRepository.deleteAll(leaving)
        personRehearsalRepository.saveAll(
            newcomers.map { member ->
                PersonRehearsal().apply {
                    this.person = member
                    this.rehearsal = rehearsal
                    this.id = PersonRehearsalId().apply {
                        personId = member.id
                        rehearsalId = rehearsal.id
                    }
                }
            }
        )

        rehearsalRepository.save(rehearsal)

        return RehearsalUpdateResponseDto(
            rehearsal = rehearsalResponse(rehearsal),
            convocation = RehearsalUpdateResponseDto.ConvocationRecount(
                retained = convoked.size - newcomers.size,
                removed = leaving.size,
                invited = newcomers.size
            )
        )
    }

    /**
     * Moves the state along the transition table, or refuses with the allowed targets named.
     *
     * Re-sending the current state is a no-op that answers the rehearsal: a form submitted twice
     * is not an error, and the client has no way to know the first one went through.
     */
    @Transactional
    override fun changeState(id: Long, state: State): RehearsalResponseDto {
        val rehearsal = rehearsalRepository.findById(id).orElseThrow { rehearsalNotFound(id) }
        val current = rehearsal.state

        if (current != state) {
            val allowed = ALLOWED_TRANSITIONS.getValue(current)
            if (state !in allowed) {
                throw InvalidRequestException(
                    "Cannot move a rehearsal from $current to $state; " +
                        "$current may only become ${allowed.joinToString(", ")}"
                )
            }
            rehearsal.state = state
            rehearsalRepository.save(rehearsal)
        }

        return rehearsalResponse(rehearsal)
    }

    override fun listPersons(id: Long): List<RehearsalPersonResponse> {
        return personRehearsalRepository.findPersonsByRehearsalId(id)
    }

    override fun listExcludedPersons(id: Long): List<RehearsalPersonResponse> {
        return personRehearsalRepository.findExcludedPersonsByRehearsalId(id)
    }

    override fun addPersons(id: Long, personIds: Set<Long>) {
        val rehearsal = rehearsalRepository.findById(id).orElseThrow { rehearsalNotFound(id) }

        val attendances = personIds.map { memberId ->
            PersonRehearsal().apply {
                this.person = personRepository.getReferenceById(memberId)
                this.rehearsal = rehearsal
                this.id = PersonRehearsalId().apply {
                    personId = memberId
                    rehearsalId = rehearsal.id
                }
            }
        }

        personRehearsalRepository.saveAll(attendances)
    }

    override fun removePersons(id: Long, personIds: Set<Long>) {
        val rehearsal = rehearsalRepository.findById(id).orElseThrow { rehearsalNotFound(id) }

        val ids = personIds.map { memberId ->
            PersonRehearsalId().apply {
                personId = memberId
                rehearsalId = rehearsal.id
            }
        }.asIterable()

        personRehearsalRepository.deleteAllByIdInBatch(ids)
    }

    /**
     * The single response shape of a rehearsal.
     *
     * Every route that answers one builds it here, so the detail, the state change and the edit
     * cannot drift apart field by field.
     */
    private fun rehearsalResponse(
        rehearsal: Rehearsal,
        attendances: Collection<PersonRehearsal> = personRehearsalRepository.findAllByRehearsalId(rehearsal.id!!)
    ): RehearsalResponseDto = RehearsalResponseDto(
        id = rehearsal.id!!,
        title = rehearsal.title,
        comment = rehearsal.comment ?: "",
        date = rehearsal.date,
        duration = rehearsal.initialDuration,
        location = rehearsal.location?.toResponse(),
        state = rehearsal.state,
        musicians = attendances
            .sortedBy { it.person.id }
            .map {
                RehearsalResponseDto.Member(
                    id = it.person.id,
                    name = it.person.fullName,
                    response = it.response,
                    attendance = it.attendance
                )
            },
        groupIds = rehearsal.groups.map { it.id }.sorted(),
    )

    private fun RehearsalLocation.toResponse() = RehearsalLocationResponse(
        id = id!!,
        name = name,
        point = point,
        active = active
    )

    /**
     * Resolves the venue the caller named, or refuses.
     *
     * An unknown id aborts the request instead of storing a rehearsal without a venue: a 404 with
     * the id in `detail` is the answer the client can act on.
     */
    private fun venueOf(locationId: Long?): RehearsalLocation? = locationId?.let { id ->
        rehearsalLocationRepository.findById(id).orElseThrow {
            EntityNotFoundException("Rehearsal location with id $id not found")
        }
    }

    /**
     * Resolves the sections the caller named.
     *
     * An id that matches nothing aborts the creation. Convoking fewer sections than the caller
     * asked for would invite the wrong people and say nothing about it.
     */
    private fun convokedGroups(groupIds: List<Long>): List<Group> {
        val requested = groupIds.distinct()
        val groups = groupRepository.findAllById(requested)

        if (groups.size != requested.size) {
            val missing = requested - groups.map { it.id }.toSet()
            val label = if (missing.size == 1) "id" else "ids"
            throw EntityNotFoundException("Group with $label ${missing.sorted().joinToString(", ")} not found")
        }

        return groups
    }

    /**
     * Union of the chosen sections, de-duplicated by person id.
     *
     * `person.group_id` is a single section, so two sections cannot overlap today. The
     * de-duplication keeps the contract from resting on that accident: `person_ensayo` is keyed
     * by (person, rehearsal), and a person shared by two convoked sections must still be invited
     * once.
     */
    private fun membersOf(groups: Collection<Group>): Collection<Person> =
        groups.asSequence()
            .flatMap { it.people.asSequence() }
            .associateBy { it.id }
            .values

    private fun rehearsalNotFound(id: Long) = EntityNotFoundException("Rehearsal with id $id not found")

    private companion object {
        const val OVERLAP_MESSAGE = "An existing rehearsal coincides with the new one."

        /**
         * The state machine, with reopening: `FINALIZED` can return to `IN_PROGRESS` because a
         * sheet closed by mistake must be correctable without deleting the rehearsal and losing
         * its attendance.
         */
        val ALLOWED_TRANSITIONS: Map<State, List<State>> = linkedMapOf(
            State.SCHEDULED to listOf(State.IN_PROGRESS, State.CANCELLED),
            State.IN_PROGRESS to listOf(State.FINALIZED, State.CANCELLED),
            State.FINALIZED to listOf(State.IN_PROGRESS),
            State.CANCELLED to listOf(State.SCHEDULED),
        )
    }
}
