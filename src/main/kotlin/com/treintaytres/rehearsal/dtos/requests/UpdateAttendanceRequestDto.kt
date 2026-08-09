package com.treintaytres.rehearsal.dtos.requests

import com.treintaytres.rehearsal.models.Attendance

data class UpdateAttendanceRequestDto(
    val rehearsalId: Long,
    val attendance: Attendance
)
