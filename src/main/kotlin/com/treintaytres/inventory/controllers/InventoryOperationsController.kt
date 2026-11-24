package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.dtos.AssignmentResponse
import com.treintaytres.inventory.dtos.ItemHistoryResponse
import com.treintaytres.inventory.dtos.LocationChangeRequest
import com.treintaytres.inventory.dtos.PersonItemAssignmentRequest
import com.treintaytres.inventory.dtos.StatusChangeRequest
import com.treintaytres.inventory.dtos.InventoryItemResponse
import com.treintaytres.inventory.services.InventoryOperationsService
import com.treintaytres.inventory.services.ItemService
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class InventoryOperationsController(
    private val operationsService: InventoryOperationsService,
    private val itemService: ItemService
) {
    @PutMapping("/people/instruments")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun assignInstrument(@RequestBody request: PersonItemAssignmentRequest): AssignmentResponse =
        operationsService.assignInstrument(request.personId, request.itemId)

    @PutMapping("/people/instruments/{personId}/{itemId}/return")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun returnInstrument(
        @PathVariable personId: Long,
        @PathVariable itemId: Long
    ): AssignmentResponse = operationsService.returnInstrument(personId, itemId)

    @PutMapping("/people/uniforms")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun assignUniform(@RequestBody request: PersonItemAssignmentRequest): AssignmentResponse =
        operationsService.assignUniform(request.personId, request.itemId)

    @PutMapping("/people/uniforms/{personId}/{itemId}/return")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun returnUniform(
        @PathVariable personId: Long,
        @PathVariable itemId: Long
    ): AssignmentResponse = operationsService.returnUniform(personId, itemId)

    @PutMapping("/instruments/{id}/location")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun changeInstrumentLocation(
        @PathVariable id: Long,
        @RequestBody request: LocationChangeRequest
    ): InventoryItemResponse {
        operationsService.changeInstrumentLocation(id, request.locationId, request.note)
        return itemService.getInstrument(id)
    }

    @PutMapping("/uniforms/{id}/location")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun changeUniformLocation(
        @PathVariable id: Long,
        @RequestBody request: LocationChangeRequest
    ): InventoryItemResponse {
        operationsService.changeUniformLocation(id, request.locationId, request.note)
        return itemService.getUniform(id)
    }

    @PutMapping("/instruments/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun changeInstrumentStatus(
        @PathVariable id: Long,
        @RequestBody request: StatusChangeRequest
    ): InventoryItemResponse {
        operationsService.changeInstrumentStatus(id, request.statusId, request.note)
        return itemService.getInstrument(id)
    }

    @PutMapping("/uniforms/{id}/status")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun changeUniformStatus(
        @PathVariable id: Long,
        @RequestBody request: StatusChangeRequest
    ): InventoryItemResponse {
        operationsService.changeUniformStatus(id, request.statusId, request.note)
        return itemService.getUniform(id)
    }

    @GetMapping("/instruments/{id}/history")
    fun instrumentHistory(@PathVariable id: Long): List<ItemHistoryResponse> = operationsService.instrumentHistory(id)

    @GetMapping("/uniforms/{id}/history")
    fun uniformHistory(@PathVariable id: Long): List<ItemHistoryResponse> = operationsService.uniformHistory(id)
}
