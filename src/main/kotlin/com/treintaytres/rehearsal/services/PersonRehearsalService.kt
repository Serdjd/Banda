package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.AttendanceMarkRequestDto
import com.treintaytres.rehearsal.models.Attendance

interface PersonRehearsalService {

    /**
     * Records what happened, one entry per `personId`.
     */
    fun takeAttendance(rehearsalId: Long, attendance: List<AttendanceMarkRequestDto>)

    /**
     * The caller's own answer about their own row.
     */
    fun respond(rehearsalId: Long, attendance: Attendance)
}
