package com.treintaytres.rehearsal.dtos.responses

import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.models.State
import java.time.Instant
import java.time.LocalTime

/**
 * A rehearsal in full: what the client needs to reopen the attendance sheet with the marks
 * already in it.
 *
 * `musicians` carries every convoked person with their own attendance, never only the caller's
 * row: the sheet is filled in by an organiser who is not the member being marked.
 *
 * `groupIds` is the convocation recorded in `ensayo_group`, not an inference from the invited
 * people. A rehearsal that predates that table reports an empty list, because the sections it
 * was convoked over were never recorded.
 */
data class RehearsalResponseDto(
    val id: Long,
    val title: String,
    val comment: String,
    val date: Instant,
    val duration: LocalTime,
    val location: RehearsalLocationResponse?,
    val state: State,
    val musicians: List<Member>,
    val groupIds: List<Long>
) {
    data class Member(
        val id: Long,
        val name: String,
        val attendance: Attendance,
    )
}
