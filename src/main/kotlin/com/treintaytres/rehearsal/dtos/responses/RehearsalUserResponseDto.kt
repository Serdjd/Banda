package com.treintaytres.rehearsal.dtos.responses

import java.time.Instant

sealed class RehearsalUserResponse(val id: Long, val name: String) {
    class RehearsalUserResponseDto(
        id: Long,
        name: String,
        val attendance: String,
        val registerAt: Instant
    ) : RehearsalUserResponse(id, name)
}