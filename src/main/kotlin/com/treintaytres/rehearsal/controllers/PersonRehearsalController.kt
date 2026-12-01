package com.treintaytres.rehearsal.controllers

import com.treintaytres.rehearsal.dtos.requests.TakeAttendanceRequestDto
import com.treintaytres.rehearsal.dtos.requests.UpdateAttendanceRequestDto
import com.treintaytres.rehearsal.services.PersonRehearsalService
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/rehearsals/users")
class PersonRehearsalController(
    private val personRehearsalService: PersonRehearsalService
) {
    @PutMapping("/takeAttendance")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun takeAttendance(@RequestBody takeAttendanceRequestDto: TakeAttendanceRequestDto): ResponseEntity<String> {

        personRehearsalService.takeAttendance(takeAttendanceRequestDto)

        return ResponseEntity.ok("Take Attendance Successfully")
    }

    /**
     * A member answers for their own row only, so this needs no role.
     */
    @PutMapping
    fun updateAttendance(@RequestBody updateAttendanceRequestDto: UpdateAttendanceRequestDto): ResponseEntity<String> {

        personRehearsalService.updateAttendance(updateAttendanceRequestDto)

        return ResponseEntity.ok("Attendance Updated")
    }
}
