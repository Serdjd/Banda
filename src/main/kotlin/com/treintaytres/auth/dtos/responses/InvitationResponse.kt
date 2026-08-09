package com.treintaytres.auth.dtos.responses

import java.time.Instant
import java.util.UUID

data class InvitationResponse(
    val token: UUID,
    val createdBy: String,
    val createdAt: Instant,
    val expiresAt: Instant,
)
