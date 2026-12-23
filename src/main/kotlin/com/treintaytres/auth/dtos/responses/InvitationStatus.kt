package com.treintaytres.auth.dtos.responses

/**
 * The state an invitation is in (S1): accepted wins over revoked, revoked over expired, and an
 * unused, unrevoked, unexpired invitation is pending.
 */
enum class InvitationStatus {
    PENDING,
    ACCEPTED,
    EXPIRED,
    REVOKED
}
