package com.treintaytres.auth.dtos.requests

data class LoginUserRequest(
    val email: String,
    val password: String,
)
