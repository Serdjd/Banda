package com.treintaytres.auth.dtos.responses

data class AuthResponse(
    val token: String,
    val tokenExpiresIn: Long,
    val refreshToken: String,
)