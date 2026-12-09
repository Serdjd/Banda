package com.treintaytres.rehearsal.dtos.requests

import com.fasterxml.jackson.databind.annotation.JsonDeserialize
import com.treintaytres.shared.deserializers.PgPointDeserializer
import org.postgresql.geometric.PGpoint

/**
 * A rehearsal venue to create or to edit.
 *
 * `active` is optional with two different meanings: on creation `null` means `true`, and on an
 * edit `null` leaves the stored value untouched, so a rename cannot reactivate a retired venue.
 *
 * `point` is optional too, and on an edit `null` **clears** the stored point: the body is a full
 * replace, not a patch, so leaving the field out means the venue no longer has coordinates.
 */
data class RehearsalLocationRequestDto(
    val name: String,
    @param:JsonDeserialize(using = PgPointDeserializer::class)
    val point: PGpoint? = null,
    val active: Boolean? = null
)
