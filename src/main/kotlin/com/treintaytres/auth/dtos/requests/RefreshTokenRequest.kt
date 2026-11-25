package com.treintaytres.auth.dtos.requests

data class RefreshTokenRequest (
    val refreshToken: String,
    val userAgent: String? = null,
    val ipAddress: String? = null,
)
