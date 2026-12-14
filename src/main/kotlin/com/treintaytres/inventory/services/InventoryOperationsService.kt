package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.AssignmentResponse
import com.treintaytres.inventory.dtos.ItemHistoryResponse
import com.treintaytres.inventory.models.Item
import com.treintaytres.inventory.models.ItemAssignment
import com.treintaytres.inventory.models.ItemHistory
import com.treintaytres.inventory.models.ItemHistoryAction
import com.treintaytres.inventory.models.ItemStatus
import com.treintaytres.inventory.models.Location
import com.treintaytres.inventory.repositories.ItemAssignmentRepository
import com.treintaytres.inventory.repositories.ItemHistoryRepository
import com.treintaytres.inventory.repositories.ItemRepository
import com.treintaytres.inventory.repositories.ItemStatusRepository
import com.treintaytres.inventory.repositories.LocationRepository
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.user.models.Person
import com.treintaytres.user.models.User
import jakarta.persistence.EntityNotFoundException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
class InventoryOperationsService(
    private val itemRepository: ItemRepository,
    private val itemAssignmentRepository: ItemAssignmentRepository,
    private val personRepository: PersonRepository,
    private val itemStatusRepository: ItemStatusRepository,
    private val locationRepository: LocationRepository,
    private val itemHistoryRepository: ItemHistoryRepository
) {
    @Transactional
    fun assign(personId: Long, itemId: Long): AssignmentResponse {
        val item = lockedItem(itemId)
        requireAvailable(item)
        require(!itemAssignmentRepository.existsByItem_IdAndReturnedAtIsNull(itemId)) {
            "Item $itemId already has an active assignment"
        }
        val person = requirePerson(personId)
        val actor = currentUser()
        val assignedStatus = activeStatus("ASSIGNED")
        val assignment = itemAssignmentRepository.save(ItemAssignment().apply {
            this.person = person
            this.item = item
            this.assignedByUser = actor
            this.assignedAt = Instant.now()
        })
        item.status = assignedStatus
        itemRepository.save(item)
        saveHistory(item, ItemHistoryAction.ASSIGNED, person, item.location, assignedStatus, null)
        return toResponse(assignment, actor)
    }

    @Transactional
    fun returnItem(personId: Long, itemId: Long): AssignmentResponse {
        val item = lockedItem(itemId)
        val assignment = itemAssignmentRepository.findByItem_IdAndReturnedAtIsNull(itemId)
            ?: throw EntityNotFoundException("Active assignment for item $itemId not found")
        require(assignment.person.id == personId) { "Item $itemId is assigned to another person" }
        assignment.returnedAt = Instant.now()
        val availableStatus = activeStatus("AVAILABLE")
        item.status = availableStatus
        val saved = itemAssignmentRepository.save(assignment)
        itemRepository.save(item)
        saveHistory(item, ItemHistoryAction.UNASSIGNED, assignment.person, item.location, availableStatus, null)
        return toResponse(saved)
    }

    @Transactional
    fun changeLocation(itemId: Long, locationId: Long?, note: String? = null) {
        val item = lockedItem(itemId)
        if (item.location?.id == locationId) return
        val location = locationId?.let { id ->
            locationRepository.findById(id).orElseThrow { EntityNotFoundException("Location with id $id not found") }
                .also { require(it.active) { "Inactive locations cannot be assigned to inventory items" } }
        }
        item.location = location
        itemRepository.save(item)
        saveHistory(item, ItemHistoryAction.LOCATION_CHANGED, activeMember(itemId), location, item.status, note)
    }

    @Transactional
    fun changeStatus(itemId: Long, statusId: Long, note: String? = null) {
        val item = lockedItem(itemId)
        val status = itemStatusRepository.findById(statusId).orElseThrow {
            EntityNotFoundException("Status with id $statusId not found")
        }
        require(status.active) { "Inactive statuses cannot be assigned to inventory items" }
        require(status.name != "ASSIGNED") { "ASSIGNED status is managed by assignment operations" }
        // S6: the detail has to name what blocked the transition. The current status alone does
        // not explain it (an item can be ASSIGNED without an active assignment), so the message
        // names both statuses and the assignment that has to be returned first.
        val activeAssignment = itemAssignmentRepository.findByItem_IdAndReturnedAtIsNull(itemId)
        if (activeAssignment != null) {
            throw IllegalArgumentException(
                "Item $itemId cannot change status from ${item.status.name} to ${status.name} " +
                    "while it has an active assignment to ${activeAssignment.person.fullName} " +
                    "(assignment ${activeAssignment.id})"
            )
        }
        if (item.status.id == status.id) return
        item.status = status
        itemRepository.save(item)
        saveHistory(item, ItemHistoryAction.STATUS_CHANGED, activeMember(itemId), item.location, status, note)
    }

    @Transactional(readOnly = true)
    fun itemHistory(itemId: Long): List<ItemHistoryResponse> {
        itemRepository.findById(itemId).orElseThrow {
            EntityNotFoundException("Item with id $itemId not found")
        }
        return itemHistoryRepository.findByItem_IdOrderByChangedAtDesc(itemId).map(::toHistoryResponse)
    }

    private fun lockedItem(itemId: Long): Item {
        itemRepository.lockById(itemId) ?: throw EntityNotFoundException("Item with id $itemId not found")
        return itemRepository.findById(itemId).orElseThrow {
            EntityNotFoundException("Item with id $itemId not found")
        }
    }

    private fun requireAvailable(item: Item) {
        require(item.status.active && item.status.name == "AVAILABLE") {
            "Item ${item.id} cannot be assigned while its status is ${item.status.name}; " +
                "only an AVAILABLE item can receive an assignment"
        }
    }

    private fun activeStatus(name: String): ItemStatus = itemStatusRepository.findByNameAndActiveTrue(name)
        ?: throw EntityNotFoundException("Status $name not found")

    private fun requirePerson(id: Long): Person = personRepository.findById(id).orElseThrow {
        EntityNotFoundException("Person with id $id not found")
    }

    private fun activeMember(itemId: Long): Person? =
        itemAssignmentRepository.findByItem_IdAndReturnedAtIsNull(itemId)?.person

    private fun saveHistory(
        item: Item,
        action: ItemHistoryAction,
        member: Person?,
        location: Location?,
        status: ItemStatus?,
        note: String?
    ) {
        itemHistoryRepository.save(ItemHistory().apply {
            this.item = item
            this.action = action
            this.member = member
            this.memberName = member?.fullName
            this.location = location
            this.status = status
            this.note = note
        })
    }

    private fun toResponse(
        assignment: ItemAssignment,
        actor: User? = assignment.assignedByUser
    ): AssignmentResponse = AssignmentResponse(
        id = assignment.id ?: 0L,
        personId = assignment.person.id,
        personName = assignment.person.fullName,
        itemId = assignment.item.id,
        itemCode = "${assignment.item.category.code}-${assignment.item.serialCode}",
        assignedAt = assignment.assignedAt,
        returnedAt = assignment.returnedAt,
        assignedById = actor?.id ?: 0L,
        assignedByName = actor?.personOrNull()?.fullName ?: actor?.email.orEmpty()
    )

    private fun toHistoryResponse(history: ItemHistory): ItemHistoryResponse = ItemHistoryResponse(
        id = history.id,
        changedAt = history.changedAt,
        action = history.action.name,
        memberId = history.member?.id,
        memberName = history.memberName,
        locationId = history.location?.id,
        location = history.location?.name,
        statusId = history.status?.id,
        status = history.status?.name,
        note = history.note
    )
}
