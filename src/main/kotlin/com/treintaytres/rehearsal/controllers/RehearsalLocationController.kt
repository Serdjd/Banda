package com.treintaytres.rehearsal.controllers

import com.treintaytres.rehearsal.dtos.requests.RehearsalLocationRequestDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalLocationResponse
import com.treintaytres.rehearsal.services.RehearsalLocationService
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/rehearsal-locations")
class RehearsalLocationController(
    private val rehearsalLocationService: RehearsalLocationService
) {

    @GetMapping
    @Operation(operationId = "listRehearsalLocations")
    fun list(): List<RehearsalLocationResponse> = rehearsalLocationService.list()

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    @Operation(operationId = "createRehearsalLocation")
    fun create(@RequestBody request: RehearsalLocationRequestDto): ResponseEntity<RehearsalLocationResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(rehearsalLocationService.create(request))

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    @Operation(operationId = "updateRehearsalLocation")
    fun update(
        @PathVariable id: Long,
        @RequestBody request: RehearsalLocationRequestDto
    ): RehearsalLocationResponse = rehearsalLocationService.update(id, request)
}
