package com.treintaytres.rehearsal.dtos.requests

import com.treintaytres.rehearsal.models.Attendance

data class TakeAttendanceRequestDto(
    val id: Long,
    val users: List<User>
) {
    data class User(
        val id: Long,
        val attendance: Attendance
    )
}
