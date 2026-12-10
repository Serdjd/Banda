package com.treintaytres.rehearsal.services

import com.treintaytres.rehearsal.dtos.requests.AttendanceMarkRequestDto
import com.treintaytres.rehearsal.models.MemberResponse

interface PersonRehearsalService {

    /**
     * Records the leader's mark, one entry per `personId`.
     *
     * Writes `attendance` only: the member's answer is the member's statement and this route
     * never touches it.
     */
    fun takeAttendance(rehearsalId: Long, attendance: List<AttendanceMarkRequestDto>)

    /**
     * The caller's own answer about their own row.
     *
     * Writes `response` only: whether the caller turned up is the leader's mark and this route
     * never touches it.
     */
    fun respond(rehearsalId: Long, response: MemberResponse)
}
