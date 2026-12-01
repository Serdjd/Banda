package com.treintaytres.rehearsal.dtos.requests

import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import com.treintaytres.shared.deserializers.PgPointDeserializer
import org.postgresql.geometric.PGpoint
import java.time.Instant
import java.time.LocalTime

/**
 * A rehearsal to create.
 *
 * `groupIds` names `group` rows, not people: a rehearsal convokes sections, and every person
 * of those sections is invited. An individual is added or dropped afterwards through
 * `PUT /rehearsals/add/{id}` and `PUT /rehearsals/remove/{id}`, so there is no per-person list
 * here — a second way to invite somebody would be a second thing to keep consistent.
 */
data class RehearsalRequestDto(
    val title: String,
    val comment: String,
    val date: Instant,
    val duration: LocalTime,
    @param:JsonDeserialize(using = PgPointDeserializer::class)
    val location: PGpoint,
    val groupIds: List<Long>
)
