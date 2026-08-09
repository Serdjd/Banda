package com.treintaytres.rehearsal.controllers

import com.treintaytres.rehearsal.dtos.requests.RehearsalRequestDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalResponseDto
import com.treintaytres.rehearsal.dtos.responses.RehearsalUserResponse
import com.treintaytres.rehearsal.dtos.responses.UserRehearsalResponseDto
import com.treintaytres.rehearsal.services.RehearsalService
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/rehearsals")
class RehearsalController(
    private val rehearsalService: RehearsalService
) {

    @PostMapping
    fun create(@RequestBody rehearsalRequestDto: RehearsalRequestDto): ResponseEntity<RehearsalResponseDto> {

        val response = rehearsalService.save(rehearsalRequestDto)

        return ResponseEntity.ok(response)
    }

    @PutMapping("/add/{id}")
    fun addUsers(
        @PathVariable id: Long,
        @RequestBody userIds: Set<Long>
    ): ResponseEntity<String> {
        rehearsalService.addUsers(id, userIds)
        return ResponseEntity.ok("Users added successfully")
    }

    @PutMapping("/remove/{id}")
    fun removeUsers(
        @PathVariable id: Long,
        @RequestBody userIds: Set<Long>
    ): ResponseEntity<String> {
        rehearsalService.removeUsers(id, userIds)
        return ResponseEntity.ok("Users removed successfully")
    }

    @DeleteMapping("/{id}")
    fun delete(@PathVariable id: Long): ResponseEntity<String> {
        rehearsalService.delete(id)
        return ResponseEntity.ok("Rehearsal with id $id has been deleted")
    }

    @GetMapping
    fun list(): List<UserRehearsalResponseDto> = rehearsalService.list()

    @GetMapping("/{id}/users")
    fun listUsers(
        @PathVariable id: Long,
        @RequestParam(required = false, defaultValue = "false") excluded: Boolean
    ): List<RehearsalUserResponse> {
        return if (excluded) rehearsalService.listExcludedUsers(id)
        else rehearsalService.listUsers(id)
    }
}