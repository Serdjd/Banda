package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.AssignmentResponse
import com.treintaytres.inventory.dtos.ItemHistoryResponse
import com.treintaytres.inventory.models.Instrument
import com.treintaytres.inventory.models.Item
import com.treintaytres.inventory.models.ItemHistory
import com.treintaytres.inventory.models.ItemHistoryAction
import com.treintaytres.inventory.models.ItemStatus
import com.treintaytres.inventory.models.Location
import com.treintaytres.inventory.models.PersonInstrument
import com.treintaytres.inventory.models.Uniform
import com.treintaytres.inventory.repositories.InstrumentRepository
import com.treintaytres.inventory.repositories.ItemHistoryRepository
import com.treintaytres.inventory.repositories.ItemStatusRepository
import com.treintaytres.inventory.repositories.LocationRepository
import com.treintaytres.inventory.repositories.PersonInstrumentRepository
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.inventory.repositories.UniformRepository
import com.treintaytres.inventory.repositories.UniformAssignmentRepository
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.PersonUniform
import com.treintaytres.user.models.User
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
class InventoryOperationsService(
    private val instrumentRepository: InstrumentRepository,
    private val uniformRepository: UniformRepository,
    private val personInstrumentRepository: PersonInstrumentRepository,
    private val personUniformRepository: UniformAssignmentRepository,
    private val personRepository: PersonRepository,
    private val itemStatusRepository: ItemStatusRepository,
    private val locationRepository: LocationRepository,
    private val itemHistoryRepository: ItemHistoryRepository
) {
    @Transactional
    fun assignInstrument(personId: Long, itemId: Long): AssignmentResponse {
        val instrument = instrumentRepository.findByIdForUpdate(itemId).orElseThrow {
            EntityNotFoundException("Instrument with id $itemId not found")
        }
        requireAvailable(instrument)
        require(!personInstrumentRepository.existsByInstrument_IdAndReturnedAtIsNull(itemId)) {
            "Instrument $itemId already has an active assignment"
        }
        val person = requirePerson(personId)
        val actor = currentUser()
        val assignedStatus = activeStatus("ASSIGNED")
        val assignment = personInstrumentRepository.save(PersonInstrument().apply {
            this.person = person
            this.instrument = instrument
            this.assignedBy = actor.personOrNull()
            this.assignedByUser = actor
            this.assignedAt = Instant.now()
        })
        instrument.status = assignedStatus
        instrumentRepository.save(instrument)
        saveHistory(instrument, ItemHistoryAction.ASSIGNED, person, instrument.location, assignedStatus, null)
        return toResponse(assignment, actor)
    }

    @Transactional
    fun returnInstrument(personId: Long, itemId: Long): AssignmentResponse {
        val instrument = instrumentRepository.findByIdForUpdate(itemId).orElseThrow {
            EntityNotFoundException("Instrument with id $itemId not found")
        }
        val assignment = personInstrumentRepository.findByInstrument_IdAndReturnedAtIsNull(itemId)
            ?: throw EntityNotFoundException("Active assignment for instrument $itemId not found")
        require(assignment.person.id == personId) { "Instrument $itemId is assigned to another person" }
        assignment.returnedAt = Instant.now()
        val availableStatus = activeStatus("AVAILABLE")
        instrument.status = availableStatus
        val saved = personInstrumentRepository.save(assignment)
        instrumentRepository.save(instrument)
        saveHistory(instrument, ItemHistoryAction.UNASSIGNED, assignment.person, instrument.location, availableStatus, null)
        return toResponse(saved)
    }

    @Transactional
    fun assignUniform(personId: Long, itemId: Long): AssignmentResponse {
        val uniform = uniformRepository.findByIdForUpdate(itemId).orElseThrow {
            EntityNotFoundException("Uniform with id $itemId not found")
        }
        requireAvailable(uniform)
        require(!personUniformRepository.existsByUniform_IdAndReturnedAtIsNull(itemId)) {
            "Uniform $itemId already has an active assignment"
        }
        val person = requirePerson(personId)
        val actor = currentUser()
        val assignedStatus = activeStatus("ASSIGNED")
        val assignment = personUniformRepository.save(PersonUniform().apply {
            this.person = person
            this.uniform = uniform
            this.assignedBy = actor.personOrNull()
            this.assignedByUser = actor
            this.assignedAt = Instant.now()
        })
        uniform.status = assignedStatus
        uniformRepository.save(uniform)
        saveHistory(uniform, ItemHistoryAction.ASSIGNED, person, uniform.location, assignedStatus, null)
        return toResponse(assignment, actor)
    }

    @Transactional
    fun returnUniform(personId: Long, itemId: Long): AssignmentResponse {
        val uniform = uniformRepository.findByIdForUpdate(itemId).orElseThrow {
            EntityNotFoundException("Uniform with id $itemId not found")
        }
        val assignment = personUniformRepository.findByUniform_IdAndReturnedAtIsNull(itemId)
            ?: throw EntityNotFoundException("Active assignment for uniform $itemId not found")
        require(assignment.person.id == personId) { "Uniform $itemId is assigned to another person" }
        assignment.returnedAt = Instant.now()
        val availableStatus = activeStatus("AVAILABLE")
        uniform.status = availableStatus
        val saved = personUniformRepository.save(assignment)
        uniformRepository.save(uniform)
        saveHistory(uniform, ItemHistoryAction.UNASSIGNED, assignment.person, uniform.location, availableStatus, null)
        return toResponse(saved)
    }

    @Transactional
    fun changeInstrumentLocation(itemId: Long, locationId: Long?, note: String? = null) {
        changeLocation(
            instrumentRepository.findByIdForUpdate(itemId).orElseThrow {
                EntityNotFoundException("Instrument with id $itemId not found")
            },
            locationId,
            note
        )
    }

    @Transactional
    fun changeUniformLocation(itemId: Long, locationId: Long?, note: String? = null) {
        changeLocation(
            uniformRepository.findByIdForUpdate(itemId).orElseThrow {
                EntityNotFoundException("Uniform with id $itemId not found")
            },
            locationId,
            note
        )
    }

    @Transactional
    fun changeInstrumentStatus(itemId: Long, statusId: Long, note: String? = null) {
        changeStatus(
            instrumentRepository.findByIdForUpdate(itemId).orElseThrow {
                EntityNotFoundException("Instrument with id $itemId not found")
            },
            statusId,
            personInstrumentRepository.existsByInstrument_IdAndReturnedAtIsNull(itemId),
            note
        )
    }

    @Transactional
    fun changeUniformStatus(itemId: Long, statusId: Long, note: String? = null) {
        changeStatus(
            uniformRepository.findByIdForUpdate(itemId).orElseThrow {
                EntityNotFoundException("Uniform with id $itemId not found")
            },
            statusId,
            personUniformRepository.existsByUniform_IdAndReturnedAtIsNull(itemId),
            note
        )
    }

    @Transactional(readOnly = true)
    fun instrumentHistory(itemId: Long): List<ItemHistoryResponse> {
        instrumentRepository.findById(itemId).orElseThrow {
            EntityNotFoundException("Instrument with id $itemId not found")
        }
        return itemHistoryRepository.findByInstrument_IdOrderByChangedAtDesc(itemId).map(::toHistoryResponse)
    }

    @Transactional(readOnly = true)
    fun uniformHistory(itemId: Long): List<ItemHistoryResponse> {
        uniformRepository.findById(itemId).orElseThrow {
            EntityNotFoundException("Uniform with id $itemId not found")
        }
        return itemHistoryRepository.findByUniform_IdOrderByChangedAtDesc(itemId).map(::toHistoryResponse)
    }

    private fun changeLocation(item: Item, locationId: Long?, note: String?): Item {
        if (item.location?.id == locationId) return item
        val location = locationId?.let { id ->
            locationRepository.findById(id).orElseThrow { EntityNotFoundException("Location with id $id not found") }
                .also { require(it.active) { "Inactive locations cannot be assigned to inventory items" } }
        }
        item.location = location
        saveItem(item)
        val member = activeMember(item)
        saveHistory(item, ItemHistoryAction.LOCATION_CHANGED, member, location, item.status, note)
        return item
    }

    private fun changeStatus(item: Item, statusId: Long, hasActiveAssignment: Boolean, note: String?): Item {
        val status = itemStatusRepository.findById(statusId).orElseThrow {
            EntityNotFoundException("Status with id $statusId not found")
        }
        require(status.active) { "Inactive statuses cannot be assigned to inventory items" }
        require(status.name != "ASSIGNED") { "ASSIGNED status is managed by assignment operations" }
        require(!hasActiveAssignment) { "Assigned inventory items cannot change status until returned" }
        if (item.status.id == status.id) return item
        item.status = status
        saveItem(item)
        saveHistory(item, ItemHistoryAction.STATUS_CHANGED, activeMember(item), item.location, status, note)
        return item
    }

    private fun requireAvailable(item: Item) {
        require(item.status.active && item.status.name == "AVAILABLE") {
            "Only AVAILABLE items can be assigned"
        }
    }

    private fun activeStatus(name: String): ItemStatus = itemStatusRepository.findByNameAndActiveTrue(name)
        ?: throw EntityNotFoundException("Status $name not found")

    private fun requirePerson(id: Long): Person = personRepository.findById(id).orElseThrow {
        EntityNotFoundException("Person with id $id not found")
    }

    private fun activeMember(item: Item): Person? = when (item) {
        is Instrument -> personInstrumentRepository.findByInstrument_IdAndReturnedAtIsNull(item.id)?.person
        is Uniform -> personUniformRepository.findByUniform_IdAndReturnedAtIsNull(item.id)?.person
        else -> null
    }

    private fun saveItem(item: Item) {
        when (item) {
            is Instrument -> instrumentRepository.save(item)
            is Uniform -> uniformRepository.save(item)
        }
    }

    private fun saveHistory(
        item: Item,
        action: ItemHistoryAction,
        member: Person?,
        location: Location?,
        status: ItemStatus?,
        note: String?
    ) {
        itemHistoryRepository.save(ItemHistory().apply {
            when (item) {
                is Instrument -> instrument = item
                is Uniform -> uniform = item
            }
            this.action = action
            this.member = member
            this.memberName = member?.fullName
            this.location = location
            this.status = status
            this.note = note
        })
    }

    private fun toResponse(assignment: PersonInstrument, actor: User? = assignment.assignedByUser): AssignmentResponse = AssignmentResponse(
        id = assignment.id ?: 0L,
        personId = assignment.person.id,
        personName = assignment.person.fullName,
        itemId = assignment.instrument.id,
        itemCode = "${assignment.instrument.category.code}-${assignment.instrument.serialCode}",
        assignedAt = assignment.assignedAt,
        returnedAt = assignment.returnedAt,
        assignedById = actor?.id ?: assignment.assignedBy?.id ?: 0L,
        assignedByName = actor?.personOrNull()?.fullName ?: actor?.email ?: assignment.assignedBy?.fullName.orEmpty()
    )

    private fun toResponse(
        assignment: PersonUniform,
        actor: User? = assignment.assignedByUser
    ): AssignmentResponse = AssignmentResponse(
        id = assignment.id ?: 0L,
        personId = assignment.person.id,
        personName = assignment.person.fullName,
        itemId = assignment.uniform.id,
        itemCode = "${assignment.uniform.category.code}-${assignment.uniform.serialCode}",
        assignedAt = assignment.assignedAt,
        returnedAt = assignment.returnedAt,
        assignedById = actor?.id ?: assignment.assignedBy?.id ?: 0L,
        assignedByName = actor?.personOrNull()?.fullName ?: actor?.email ?: assignment.assignedBy?.fullName.orEmpty()
    )

    private fun toHistoryResponse(history: ItemHistory): ItemHistoryResponse = ItemHistoryResponse(
        id = history.id,
        changedAt = history.changedAt,
        action = history.action.name.lowercase(),
        memberId = history.member?.id,
        memberName = history.memberName,
        locationId = history.location?.id,
        location = history.location?.name,
        statusId = history.status?.id,
        status = history.status?.name,
        note = history.note
    )
}
