package com.treintaytres.rehearsal.dtos.responses

import com.fasterxml.jackson.databind.annotation.JsonSerialize
import com.treintaytres.rehearsal.models.Attendance
import com.treintaytres.rehearsal.models.State
import com.treintaytres.shared.deserializers.PgPointSerializer
import org.postgresql.geometric.PGpoint
import java.time.Instant
import java.time.LocalTime

data class RehearsalResponseDto(
    val id: Long,
    val title: String,
    val comment: String,
    val date: Instant,
    val duration: LocalTime,
    @param:JsonSerialize(using = PgPointSerializer::class)
    val location: PGpoint,
    val state: State,
    val musicians: List<Member>
) {
    data class Member(
        val id: Long,
        val name: String,
        val attendance: Attendance,
    )
}
