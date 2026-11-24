package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.dtos.AssignmentResponse
import com.treintaytres.inventory.dtos.InstrumentCreationDto
import com.treintaytres.inventory.dtos.InventoryItemResponse
import com.treintaytres.inventory.dtos.ItemHistoryResponse
import com.treintaytres.inventory.dtos.ItemUpdateRequest
import com.treintaytres.inventory.dtos.LocationChangeRequest
import com.treintaytres.inventory.dtos.PersonItemAssignmentRequest
import com.treintaytres.inventory.dtos.StatusChangeRequest
import com.treintaytres.inventory.dtos.UniformCreationDto
import com.treintaytres.inventory.services.InventoryOperationsService
import com.treintaytres.inventory.services.ItemService
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
class ItemController(
    private val itemService: ItemService,
    private val operationsService: InventoryOperationsService
) {
    @GetMapping("/items")
    fun items(@RequestParam(required = false) type: String?): List<InventoryItemResponse> {
        require(type == null || type == "instrument" || type == "uniform") {
            "Item type must be 'instrument' or 'uniform'"
        }
        return when (type) {
            "instrument" -> itemService.listInstruments()
            "uniform" -> itemService.listUniforms()
            else -> itemService.listItems()
        }
    }

    @GetMapping("/items/{id}")
    fun item(@PathVariable id: Long): InventoryItemResponse = itemService.getItem(id)

    @PostMapping("/items/instruments")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun createInstrument(@RequestBody request: InstrumentCreationDto): ResponseEntity<InventoryItemResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(itemService.createInstrument(request))

    @PostMapping("/items/uniforms")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun createUniform(@RequestBody request: UniformCreationDto): ResponseEntity<InventoryItemResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(itemService.createUniform(request))

    @PutMapping("/items/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun updateItem(
        @PathVariable id: Long,
        @RequestBody request: ItemUpdateRequest
    ): InventoryItemResponse = itemService.updateItem(id, request)

    @PutMapping("/items/assignments")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun assign(@RequestBody request: PersonItemAssignmentRequest): AssignmentResponse =
        operationsService.assign(request.personId, request.itemId)

    @PutMapping("/items/assignments/{personId}/{itemId}/return")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun returnItem(
        @PathVariable personId: Long,
        @PathVariable itemId: Long
    ): AssignmentResponse = operationsService.returnItem(personId, itemId)

    @PutMapping("/items/{id}/location")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun changeLocation(
        @PathVariable id: Long,
        @RequestBody request: LocationChangeRequest
    ): InventoryItemResponse {
        operationsService.changeLocation(id, request.locationId, request.note)
        return itemService.getItem(id)
    }

    @PutMapping("/items/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun changeStatus(
        @PathVariable id: Long,
        @RequestBody request: StatusChangeRequest
    ): InventoryItemResponse {
        operationsService.changeStatus(id, request.statusId, request.note)
        return itemService.getItem(id)
    }

    @GetMapping("/items/{id}/history")
    fun itemHistory(@PathVariable id: Long): List<ItemHistoryResponse> = operationsService.itemHistory(id)
}
