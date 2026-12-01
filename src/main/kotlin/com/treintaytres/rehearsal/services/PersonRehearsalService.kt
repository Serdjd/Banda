package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.TakeAttendanceRequestDto
import com.treintaytres.rehearsal.dtos.requests.UpdateAttendanceRequestDto

interface PersonRehearsalService {

    fun takeAttendance(takeAttendance: TakeAttendanceRequestDto)

    fun updateAttendance(updateAttendance: UpdateAttendanceRequestDto)
}
