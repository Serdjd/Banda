package com.treintaytres.rehearsal.controllers

import com.treintaytres.rehearsal.dtos.requests.AttendanceMarkRequestDto
import com.treintaytres.rehearsal.dtos.requests.AttendanceResponseRequestDto
import com.treintaytres.rehearsal.services.PersonRehearsalService
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * The two ways attendance changes, and who may use each.
 *
 * `PUT /rehearsals/{id}/attendance` is the organiser recording what happened, one entry per
 * `personId`; `PUT /rehearsals/{id}/response` is a member answering for their own row. The
 * rehearsal is a path segment in both, so a body can never name a different rehearsal than
 * the one being written. Each route writes one column: the mark, or the answer.
 */
@RestController
@RequestMapping("/rehearsals")
class PersonRehearsalController(
    private val personRehearsalService: PersonRehearsalService
) {
    @PutMapping("/{id}/attendance")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    @Operation(operationId = "takeAttendance")
    fun takeAttendance(
        @PathVariable id: Long,
        @RequestBody attendance: List<AttendanceMarkRequestDto>
    ): ResponseEntity<String> {

        personRehearsalService.takeAttendance(id, attendance)

        return ResponseEntity.ok("Attendance recorded")
    }

    /**
     * A member answers for their own row only, so this needs no role: the service resolves
     * the caller from the authenticated user and writes nothing else.
     */
    @PutMapping("/{id}/response")
    @Operation(operationId = "respondToRehearsal")
    fun respond(
        @PathVariable id: Long,
        @RequestBody request: AttendanceResponseRequestDto
    ): ResponseEntity<String> {

        personRehearsalService.respond(id, request.response)

        return ResponseEntity.ok("Response recorded")
    }
}
