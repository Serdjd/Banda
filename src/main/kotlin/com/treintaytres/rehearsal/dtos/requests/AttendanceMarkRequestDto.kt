package com.treintaytres.rehearsal.dtos.requests

import com.treintaytres.rehearsal.models.Attendance

/**
 * One entry of an organiser's batch: the member being marked and what happened.
 *
 * `personId` names the member's `person` row, which is what `person_ensayo` is keyed by. It
 * is never the caller: marking a batch records each submitted member, not the actor.
 *
 * The value is the leader's mark only — `PENDING`, `ATTENDED` or `MISSES`. `PENDING` is
 * accepted so a mark can be cleared. The member's answer is not part of this body at all: it
 * lives in its own column and this route never writes it.
 */
data class AttendanceMarkRequestDto(
    val personId: Long,
    val attendance: Attendance
)
