package com.treintaytres.auth.dtos.requests

import jakarta.validation.constraints.Size

data class RegisterUserRequest(
    val email: String,
    /** 8 is the application minimum; 72 is BCrypt's input limit, so anything longer would be cut. */
    @field:Size(min = 8, max = 72) val password: String,
    val username: String,
    val surnames: String,
    val invitationToken: String,
    val phone: String,
    val playedInstrumentTypeIds: Set<Long> = emptySet(),
    /**
     * The section the person chooses at signup (S2). Only used when no member record exists for
     * their phone yet and the invitation names no section; an existing member keeps its own.
     */
    val groupId: Long? = null
)
