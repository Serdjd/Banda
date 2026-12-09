package com.treintaytres.rehearsal.dtos.responses

import java.time.Instant

/**
 * One rehearsal as the caller's own sheet lists it.
 *
 * `response` is what the member answered and `attendance` is what the leader marked; they are
 * two fields because they are two facts, and a member who confirmed but was never marked reads
 * `CONFIRMED` next to `PENDING`.
 */
data class PersonRehearsalResponseDto(
    val id: Long,
    val title: String,
    val date: Instant,
    val state: String,
    val response: String,
    val attendance: String,
)
