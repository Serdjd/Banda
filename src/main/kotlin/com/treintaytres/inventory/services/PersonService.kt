package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.PeopleListResponse
import com.treintaytres.inventory.dtos.PersonOverviewResponse
import com.treintaytres.inventory.dtos.PersonUpsertRequest
import com.treintaytres.inventory.dtos.PersonResponseDto
import com.treintaytres.inventory.dtos.CatalogReferenceResponse
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.shared.models.Tag
import com.treintaytres.shared.repositories.TagRepository
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.PlayedInstrumentType
import com.treintaytres.user.models.Role
import com.treintaytres.user.repositories.GroupRepository
import com.treintaytres.user.repositories.PlayedInstrumentTypeRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class PersonService (
    private val personRepository: PersonRepository,
    private val groupRepository: GroupRepository,
    private val tagRepository: TagRepository,
    private val playedInstrumentTypeRepository: PlayedInstrumentTypeRepository
) {

    @Transactional(readOnly = true)
    fun listPeople(): List<PersonResponseDto> = personRepository.findAll().map(::toResponse)

    @Transactional(readOnly = true)
    fun getPerson(id: Long): PersonResponseDto {
        val person = personRepository.findById(id).orElseThrow {
            EntityNotFoundException("Person with id $id not found")
        }
        return toResponse(person)
    }

    @Transactional
    fun createPerson(request: PersonUpsertRequest): PersonResponseDto {
        val group = activeGroup(request.groupId)
        val tags = activeTags(request.tagIds)
        val playedTypes = activePlayedTypes(request.playedInstrumentTypeIds)
        val person = personRepository.save(Person().apply {
            fullName = requiredName(request.fullName)
            phone = requiredPhone(request.phone)
            federated = request.federated
            this.group = group
            this.tags = tags.toMutableSet()
            playedInstrumentTypes = playedTypes.toMutableSet()
        })
        return toResponse(person)
    }

    @Transactional
    fun updatePerson(id: Long, request: PersonUpsertRequest): PersonResponseDto {
        val person = personRepository.findById(id).orElseThrow {
            EntityNotFoundException("Person with id $id not found")
        }
        val group = if (request.groupId == person.group.id) person.group else activeGroup(request.groupId)
        if (person.group.id != group.id) {
            val userId = person.user?.id
            if (userId != null &&
                (person.user?.role == Role.GROUP_LEADER || groupRepository.existsByLeaderId(userId))
            ) {
                throw IllegalArgumentException("Remove the group leader appointment before changing the person's group")
            }
        }
        val tags = activeTags(request.tagIds, person.tags.map { it.id }.toSet())
        val playedTypes = activePlayedTypes(
            request.playedInstrumentTypeIds,
            person.playedInstrumentTypes.map { it.id }.toSet()
        )
        person.fullName = requiredName(request.fullName)
        person.phone = requiredPhone(request.phone)
        person.federated = request.federated
        person.group = group
        person.tags = tags.toMutableSet()
        val playedTypeIds = playedTypes.map { it.id }.toSet()
        person.playedInstrumentTypes = playedTypes.toMutableSet()
        // The primary instrument lives in its own column (S10), so replacing the played set
        // cannot keep it honest on its own: without this, removing the instrument that is the
        // member's primary would leave a primary they no longer play.
        val primaryId = person.primaryPlayedInstrumentType?.id
        if (primaryId != null && primaryId !in playedTypeIds) {
            person.primaryPlayedInstrumentType = null
        }
        return toResponse(personRepository.save(person))
    }

    fun listAll() : PeopleListResponse {
        val people = personRepository.getAll()
            .map {
                PersonOverviewResponse(
                    id = it.id,
                    fullName = it.fullName,
                    instrument = it.instrument,
                    suit = it.suit,
                    itemsAssigned = it.itemsAssigned
                )
            }

        return people;
    }

    fun filterByGroup(groupId: Long) : PeopleListResponse {
        val people = personRepository.getAllByGroupId(groupId)
            .map {
                PersonOverviewResponse(
                    id = it.id,
                    fullName = it.fullName,
                    instrument = it.instrument,
                    suit = it.suit,
                    itemsAssigned = it.itemsAssigned
                )
            }

        return people;
    }

    fun filterByName(name: String) : PeopleListResponse {
        val people = personRepository.findPeopleByFullName(name)
            .map {
                PersonOverviewResponse(
                    id = it.id,
                    fullName = it.fullName,
                    instrument = it.instrument,
                    suit = it.suit,
                    itemsAssigned = it.itemsAssigned
                )
            }

        return people;
    }

    private fun activeGroup(groupId: Long) = groupRepository.findById(groupId).orElseThrow {
        EntityNotFoundException("Group with id $groupId not found")
    }.also { require(it.active) { "Inactive groups cannot be selected for new people" } }

    private fun activeTags(ids: Set<Long>, preservedInactiveIds: Set<Long> = emptySet()): List<Tag> {
        val entries = tagRepository.findAllById(ids).toList()
        require(entries.size == ids.size && entries.all { it.active || it.id in preservedInactiveIds }) {
            "All selected tags must exist and be active"
        }
        return entries
    }

    private fun activePlayedTypes(
        ids: Set<Long>,
        preservedInactiveIds: Set<Long> = emptySet()
    ): List<PlayedInstrumentType> {
        val entries = playedInstrumentTypeRepository.findAllById(ids).toList()
        require(entries.size == ids.size && entries.all { it.active || it.id in preservedInactiveIds }) {
            "All selected played instrument types must exist and be active"
        }
        return entries
    }

    private fun requiredName(fullName: String): String {
        require(fullName.isNotBlank()) { "Person name must not be blank" }
        return fullName.trim()
    }

    private fun requiredPhone(phone: String): String {
        val normalized = phone.trim()
        require(normalized.isNotEmpty()) { "Person phone must not be blank" }
        require(normalized.length <= 12) { "Person phone must not exceed 12 characters" }
        return normalized
    }

    private fun toResponse(person: Person) = PersonResponseDto(
        id = person.id,
        fullName = person.fullName,
        phone = person.phone,
        federated = person.federated,
        groupId = person.group.id,
        groupName = person.group.name,
        tags = person.tags.map { CatalogReferenceResponse(it.id, it.name) }.sortedBy { it.name },
        playedInstrumentTypes = person.playedInstrumentTypes
            .map { CatalogReferenceResponse(it.id, it.name) }
            .sortedBy { it.name }
)
}
