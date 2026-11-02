package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.dtos.InstrumentCreationDto
import com.treintaytres.inventory.dtos.InstrumentUpdateRequest
import com.treintaytres.inventory.dtos.InventoryItemResponse
import com.treintaytres.inventory.dtos.UniformCreationDto
import com.treintaytres.inventory.dtos.UniformUpdateRequest
import com.treintaytres.inventory.services.ItemService
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class InventoryController(private val itemService: ItemService) {
    @GetMapping("/instruments")
    fun instruments(): List<InventoryItemResponse> = itemService.listInstruments()

    @GetMapping("/instruments/{id}")
    fun instrument(@PathVariable id: Long): InventoryItemResponse = itemService.getInstrument(id)

    @PostMapping("/instruments")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun createInstrument(@RequestBody request: InstrumentCreationDto): ResponseEntity<InventoryItemResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(itemService.createInstrument(request))

    @PutMapping("/instruments/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun updateInstrument(
        @PathVariable id: Long,
        @RequestBody request: InstrumentUpdateRequest
    ): InventoryItemResponse = itemService.updateInstrument(id, request)

    @GetMapping("/uniforms")
    fun uniforms(): List<InventoryItemResponse> = itemService.listUniforms()

    @GetMapping("/uniforms/{id}")
    fun uniform(@PathVariable id: Long): InventoryItemResponse = itemService.getUniform(id)

    @PostMapping("/uniforms")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun createUniform(@RequestBody request: UniformCreationDto): ResponseEntity<InventoryItemResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(itemService.createUniform(request))

    @PutMapping("/uniforms/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun updateUniform(
        @PathVariable id: Long,
        @RequestBody request: UniformUpdateRequest
    ): InventoryItemResponse = itemService.updateUniform(id, request)
}
