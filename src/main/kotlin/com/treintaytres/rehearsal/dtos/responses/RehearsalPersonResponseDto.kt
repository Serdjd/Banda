package com.treintaytres.rehearsal.dtos.responses

import java.time.Instant

sealed class RehearsalPersonResponse(val id: Long, val name: String) {
    /**
     * Instantiable projection for queries that select only id and name.
     *
     * Hibernate instantiates this class from the select list, so the base type cannot be
     * used directly: it is sealed, and instantiating it fails at query execution time.
     */
    class Summary(id: Long, name: String) : RehearsalPersonResponse(id, name)

    /**
     * A convoked person with both facts about them: `response` is the member's answer and
     * `attendance` is the leader's mark, in their own columns.
     */
    class RehearsalPersonResponseDto(
        id: Long,
        name: String,
        val response: String,
        val attendance: String,
        val registerAt: Instant
    ) : RehearsalPersonResponse(id, name)
}
