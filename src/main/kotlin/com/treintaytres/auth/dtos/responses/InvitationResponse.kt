package com.treintaytres.auth.dtos.responses

import java.time.Instant
import java.util.UUID

data class InvitationResponse(
    val token: UUID,
    val inviteeMail: String,
    /** The section the invitation names, or null when it asked only for the email (S1). */
    val groupId: Long?,
    val createdBy: String,
    val createdAt: Instant,
    val expiresAt: Instant,
)
