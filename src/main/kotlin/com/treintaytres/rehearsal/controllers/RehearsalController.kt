package com.treintaytres.rehearsal.controllers

import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.responses.PersonRehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalPersonResponse
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto
import com.treintaytres.rehearsal.services.RehearsalService
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.*

/**
 * Rehearsals are readable by any authenticated user; only `ADMIN` and `GROUP_LEADER` may
 * create, modify or delete them.
 */
@RestController
@RequestMapping("/rehearsals")
class RehearsalController(
    private val rehearsalService: RehearsalService
) {

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun create(@RequestBody rehearsalRequestDto: RehearsalRequestDto): ResponseEntity<RehearsalResponseDto> {

        val response = rehearsalService.save(rehearsalRequestDto)

        return ResponseEntity.ok(response)
    }

    @PutMapping("/add/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun addPersons(
        @PathVariable id: Long,
        @RequestBody personIds: Set<Long>
    ): ResponseEntity<String> {
        rehearsalService.addPersons(id, personIds)
        return ResponseEntity.ok("Users added successfully")
    }

    @PutMapping("/remove/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun removePersons(
        @PathVariable id: Long,
        @RequestBody personIds: Set<Long>
    ): ResponseEntity<String> {
        rehearsalService.removePersons(id, personIds)
        return ResponseEntity.ok("Users removed successfully")
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun delete(@PathVariable id: Long): ResponseEntity<String> {
        rehearsalService.delete(id)
        return ResponseEntity.ok("Rehearsal with id $id has been deleted")
    }

    @GetMapping
    fun list(): List<PersonRehearsalResponseDto> = rehearsalService.list()

    /**
     * The members a rehearsal convoked, and with `excluded=true` the members it did not.
     *
     * Both carry people — id, name and, for the convoked ones, their attendance — so the route
     * is named after members, the same word the `members` endpoints already use for a person.
     */
    @GetMapping("/{id}/members")
    fun listPersons(
        @PathVariable id: Long,
        @RequestParam(required = false, defaultValue = "false") excluded: Boolean
    ): List<RehearsalPersonResponse> {
        return if (excluded) rehearsalService.listExcludedPersons(id)
        else rehearsalService.listPersons(id)
    }
}
