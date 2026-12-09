package com.treintaytres.rehearsal.dtos.requests

import com.treintaytres.rehearsal.models.State

/** The state a rehearsal is asked to move to through `PUT /rehearsals/{id}/state`. */
data class RehearsalStateRequestDto(
    val state: State
)
