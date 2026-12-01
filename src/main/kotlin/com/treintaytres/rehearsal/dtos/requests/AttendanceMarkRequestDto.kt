package com.treintaytres.rehearsal.dtos.requests

import com.treintaytres.rehearsal.models.Attendance

/**
 * One entry of an organiser's batch: the member being marked and what happened.
 *
 * `personId` names the member's `person` row, which is what `person_ensayo` is keyed by. It
 * is never the caller: marking a batch records each submitted member, not the actor.
 */
data class AttendanceMarkRequestDto(
    val personId: Long,
    val attendance: Attendance
)
