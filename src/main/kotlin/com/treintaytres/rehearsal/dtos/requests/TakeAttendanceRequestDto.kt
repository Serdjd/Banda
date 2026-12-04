package com.treintaytres.rehearsal.dtos.requests

import com.treintaytres.rehearsal.models.Attendance

/**
 * Attendance taken for one rehearsal.
 *
 * `users` and its `id` keep their original wire names: each `id` is a person id, the member
 * being marked, and never the caller's.
 */
data class TakeAttendanceRequestDto(
    val id: Long,
    val users: List<Member>
) {
    data class Member(
        val id: Long,
        val attendance: Attendance
    )
}
