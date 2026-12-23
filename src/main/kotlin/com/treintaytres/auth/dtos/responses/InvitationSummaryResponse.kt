package com.treintaytres.auth.dtos.responses

import java.time.Instant
import java.util.UUID

/**
 * One sent invitation as the management view reads it (S1/S2).
 *
 * `acceptedAt` and `revokedAt` are the stored facts behind `status`; the status itself is derived
 * with accepted first, then revoked, then expired, otherwise pending.
 */
data class InvitationSummaryResponse(
    val id: Long,
    val token: UUID,
    val inviteeMail: String?,
    val groupId: Long?,
    val groupName: String?,
    val createdBy: String,
    val createdAt: Instant,
    val expiresAt: Instant,
    val acceptedAt: Instant?,
    val revokedAt: Instant?,
    val status: InvitationStatus
)
