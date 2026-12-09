package com.treintaytres.rehearsal.dtos.requests

import com.treintaytres.rehearsal.models.MemberResponse

/**
 * A member's own answer about a rehearsal they are convoked to.
 *
 * The rehearsal lives in the path and the member is the authenticated user, so the body can
 * only decide the answer: there is no `personId` here, and a request that sends one cannot
 * redirect the write to somebody else's row.
 *
 * All three values of [MemberResponse] are accepted, including `INVITED`: withdrawing an
 * answer is an answer, and it is how a member who said "yes" and then could not come leaves
 * the sheet. Whether the member turned up is not part of this body — that is the leader's
 * mark, stored in its own column.
 */
data class AttendanceResponseRequestDto(
    val response: MemberResponse
)
