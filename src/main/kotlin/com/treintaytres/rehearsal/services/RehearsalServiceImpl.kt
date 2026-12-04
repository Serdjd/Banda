package com.treintaytres.rehearsal.services

import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.responses.PersonRehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalPersonResponse
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto
import com.treintaytres.rehearsal.models.PersonRehearsal
import com.treintaytres.rehearsal.models.PersonRehearsalId
import com.treintaytres.rehearsal.models.Rehearsal
import com.treintaytres.rehearsal.repository.PersonRehearsalRepository
import com.treintaytres.rehearsal.repository.RehearsalRepository
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.shared.service.MailService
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

            if (res) throw Exception("An existing rehearsal coincides with the new one.")
        }

        val user = currentUser()

        val sections = convokedGroups(rehearsalRequestDto.groupIds)

        val rehearsal =  rehearsalRepository.save<Rehearsal>(
            Rehearsal().apply {
                title = rehearsalRequestDto.title
                comment = rehearsalRequestDto.comment
                date = rehearsalRequestDto.date
                initialDuration = rehearsalRequestDto.duration
                location = rehearsalRequestDto.location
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
                    id = PersonRehearsalId().apply {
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

        return RehearsalResponseDto(
            id = rehearsal.id!!,
            title = rehearsal.title,
            comment = rehearsal.comment ?: "",
            date = rehearsal.date,
            duration = rehearsal.initialDuration,
            location = rehearsal.location,
            state = rehearsal.state,
            musicians = attendances.map {
                RehearsalResponseDto.Member(
                    id = it.person.id,
                    name = it.person.fullName,
                    attendance = it.attendance
                )
            },
        )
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

        val rehearsal = rehearsalRepository.findById(id).orElseThrow { EntityNotFoundException() }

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
        val rehearsal = rehearsalRepository.findById(id).orElseThrow { EntityNotFoundException() }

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
        val rehearsal = rehearsalRepository.findById(id).orElseThrow { EntityNotFoundException() }

        val ids = personIds.map { memberId ->
            PersonRehearsalId().apply {
                personId = memberId
                rehearsalId = rehearsal.id
            }
        }.asIterable()

        personRehearsalRepository.deleteAllByIdInBatch(ids)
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
}
