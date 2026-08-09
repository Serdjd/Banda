package com.treintaytres.rehearsal.controllers

import com.treintaytres.rehearsal.dtos.requests.TakeAttendanceRequestDto
import com.treintaytres.rehearsal.dtos.requests.UpdateAttendanceRequestDto
import com.treintaytres.rehearsal.services.UserRehearsalService
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/rehearsals/users")
class UserRehearsalController(
    private val userRehearsalService: UserRehearsalService
) {
    @PutMapping("/takeAttendance")
    fun takeAttendance(@RequestBody takeAttendanceRequestDto: TakeAttendanceRequestDto): ResponseEntity<String> {

        userRehearsalService.takeAttendance(takeAttendanceRequestDto)

        return ResponseEntity.ok("Take Attendance Successfully")
    }

    @PutMapping
    fun updateAttendance(@RequestBody updateAttendanceRequestDto: UpdateAttendanceRequestDto): ResponseEntity<String> {

        userRehearsalService.updateAttendance(updateAttendanceRequestDto)

        return ResponseEntity.ok("Attendance Updated")
    }
}