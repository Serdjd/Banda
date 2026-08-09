package com.treintaytres.rehearsal.dtos.requests

import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import com.treintaytres.shared.deserializers.PgPointDeserializer
import org.postgresql.geometric.PGpoint
import java.time.Instant
import java.time.LocalTime

data class RehearsalRequestDto(
    val title: String,
    val comment: String,
    val date: Instant,
    val duration: LocalTime,
    @param:JsonDeserialize(using = PgPointDeserializer::class)
    val location: PGpoint,
    val musicianIds: List<Long>
)
