package com.treintaytres.rehearsal.dtos.responses

import java.time.Instant

data class PersonRehearsalResponseDto(
    val id: Long,
    val title: String,
    val date: Instant,
    val state: String,
    val attendance: String,
)
