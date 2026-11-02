package com.treintaytres.rehearsal.dtos.responses

import java.time.Instant

sealed class RehearsalUserResponse(val id: Long, val name: String) {
    /**
     * Instantiable projection for queries that select only id and name.
     *
     * Hibernate instantiates this class from the select list, so the base type cannot be
     * used directly: it is sealed, and instantiating it fails at query execution time.
     */
    class Summary(id: Long, name: String) : RehearsalUserResponse(id, name)

    class RehearsalUserResponseDto(
        id: Long,
        name: String,
        val attendance: String,
        val registerAt: Instant
    ) : RehearsalUserResponse(id, name)
}