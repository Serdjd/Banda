package com.treintaytres.auth.dtos.requests

data class RegisterUserRequest(
    val email: String,
    val password: String,
    val username: String,
    val surnames: String,
    val invitationToken: String,
    val phone: String,
    val playedInstrumentTypeIds: Set<Long> = emptySet()
)
