package com.treintaytres.rehearsal.services

import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.responses.PersonRehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalLocationResponse
import com.treintaytres.rehearsal.dtos.responses.RehearsalPersonResponse
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto
import com.treintaytres.rehearsal.models.PersonRehearsal
import com.treintaytres.rehearsal.models.PersonRehearsalId
import com.treintaytres.rehearsal.models.Rehearsal
import com.treintaytres.rehearsal.models.RehearsalLocation
import com.treintaytres.rehearsal.repository.PersonRehearsalRepository
import com.treintaytres.rehearsal.repository.RehearsalLocationRepository
import com.treintaytres.rehearsal.repository.RehearsalRepository
import com.treintaytres.shared.service.MailService
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.repositories.GroupRepository
import jakarta.persistence.EntityNotFoundException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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

    override fun list(): List<PersonRehearsalResponseDto> {
        // A login without a person has no attendance to read; that account state is valid and
        // answers an empty list instead of failing the whole listing.
        val personId = currentUser().personOrNull()?.id ?: return emptyList()
        return personRehearsalRepository.findRehearsalsByPersonId(personId)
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

    }
}
