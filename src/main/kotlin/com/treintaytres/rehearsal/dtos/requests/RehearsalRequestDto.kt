package com.treintaytres.rehearsal.dtos.requests

import java.time.Instant
import java.time.LocalTime

/**
 * A rehearsal to create, or to replace in full through `PUT /rehearsals/{id}`.
 *
 * `groupIds` names `group` rows, not people: a rehearsal convokes sections, and every person
 * of those sections is invited. On an edit the submitted sections are the whole convocation
 * afterwards. An individual is added or dropped afterwards through `PUT /rehearsals/add/{id}`
 * and `PUT /rehearsals/remove/{id}`, so there is no per-person list here — a second way to
 * invite somebody would be a second thing to keep consistent.
 *
 * `locationId` names a row of the rehearsal venue catalog. `null` is accepted and means the
 * rehearsal has no venue, which is the only honest answer for the rehearsals that predate the
 * catalog: their point column has coordinates but no name, so no venue can be derived for them.
 * The venue is not a `PGpoint` any more because a point has no name to show on a button.
 */
data class RehearsalRequestDto(
    val title: String,
    val comment: String,
    val date: Instant,
    val duration: LocalTime,
    val locationId: Long? = null,
    val groupIds: List<Long>
)
