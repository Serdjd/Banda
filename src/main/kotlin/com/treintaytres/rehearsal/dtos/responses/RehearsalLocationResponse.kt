package com.treintaytres.rehearsal.dtos.responses

import com.fasterxml.jackson.databind.annotation.JsonSerialize
import com.treintaytres.shared.deserializers.PgPointSerializer
import org.postgresql.geometric.PGpoint

/**
 * A rehearsal venue as the client reads it: the name it renders on the button, the point it
 * hands to the device's map app when there is one, and whether it is still offered.
 *
 * The list returns retired venues too, so the client filters on `active` instead of the server
 * hiding a row the leader may still need to reopen.
 */
data class RehearsalLocationResponse(
    val id: Long,
    val name: String,
    @param:JsonSerialize(using = PgPointSerializer::class)
    val point: PGpoint?,
    val active: Boolean
)
