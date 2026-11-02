package com.treintaytres.inventory.controllers

import com.treintaytres.inventory.dtos.PersonResponseDto
import com.treintaytres.inventory.dtos.PersonUpsertRequest
import com.treintaytres.inventory.services.PersonService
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
class PersonController(private val personService: PersonService) {
    @GetMapping("/people")
    fun people(): List<PersonResponseDto> = personService.listPeople()

    @GetMapping("/people/{id}")
    fun person(@PathVariable id: Long): PersonResponseDto = personService.getPerson(id)

    @PostMapping("/people")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun createPerson(@RequestBody request: PersonUpsertRequest): ResponseEntity<PersonResponseDto> =
        ResponseEntity.status(HttpStatus.CREATED).body(personService.createPerson(request))

    @PutMapping("/people/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun updatePerson(
        @PathVariable id: Long,
        @RequestBody request: PersonUpsertRequest
    ): PersonResponseDto = personService.updatePerson(id, request)
}
