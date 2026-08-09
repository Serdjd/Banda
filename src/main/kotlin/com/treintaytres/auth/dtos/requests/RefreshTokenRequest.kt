package com.treintaytres.auth.dtos.requests

data class RefreshTokenRequest (
    val token: String,
    val refreshToken: String,
    val userAgent: String,
    val ipAddress: String,
)