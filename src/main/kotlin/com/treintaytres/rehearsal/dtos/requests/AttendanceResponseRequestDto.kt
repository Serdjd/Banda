package com.treintaytres.rehearsal.dtos.requests

import com.treintaytres.rehearsal.models.Attendance

/**
 * A member's own answer about a rehearsal they are convoked to.
 *
 * The rehearsal lives in the path, so the only thing the body can decide is the answer. It
 * is limited to `CONFIRMED` and `DENIED`: whether the member turned up is recorded by the
 * organiser, not claimed by the member.
 */
data class AttendanceResponseRequestDto(
    val attendance: Attendance
)
