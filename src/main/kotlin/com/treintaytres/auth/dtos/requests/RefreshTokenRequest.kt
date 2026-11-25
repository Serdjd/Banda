package com.treintaytres.auth.dtos.requests

data class RefreshTokenRequest (
    val refreshToken: String? = null,
    val userAgent: String? = null,
    val ipAddress: String? = null,
)
