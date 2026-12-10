package com.treintaytres.rehearsal.dtos.responses

import java.time.Instant

/**
 * One rehearsal as the caller's own sheet lists it.
 *
 * `response` is what the member answered and `attendance` is what the leader marked; they are
 * two fields because they are two facts, and a member who confirmed but was never marked reads
 * `CONFIRMED` next to `PENDING`.
 *
 * `convoked` and `marked` are the rehearsal's own counts — how many people it convoked and how
 * many of them already carry a mark — and not the caller's: a leader running the month needs to
 * know which finished rehearsals still have no attendance registered, and reading that one
 * rehearsal at a time is one extra request per row on the screen. `attendanceRecorded` is
 * `marked > 0`, so the client does not have to compare two numbers.
 *
 * A caller who is not convoked to a rehearsal the listing shows them — an `ADMIN` or a
 * `GROUP_LEADER` reads the whole month — has no row of their own there, and those two fields are
 * then `null`. Answering `INVITED`/`PENDING` would claim a convocation the caller never had: the
 * client would render "invited" badges for a whole month of rehearsals they were not invited to.
 * The counts still describe the rehearsal, which is what that caller is reading it for.
 */
data class PersonRehearsalResponseDto(
    val id: Long,
    val title: String,
    val date: Instant,
    val state: String,
    val response: String?,
    val attendance: String?,
    val convoked: Int,
    val marked: Int,
    val attendanceRecorded: Boolean,
)
