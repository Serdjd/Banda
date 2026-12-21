package com.treintaytres.auth.dtos.requests

/**
 * An invitation, asked for by email only (S1).
 *
 * The section is optional on purpose — the owner's request, verbatim: «no tiene ningún sentido q
 * para invitar a alguien te pida el grupo al que pertenece. Porque puede ser ya una persona creada
 * con grupo asignado previamente.» A person who has no member record yet states their section at
 * signup instead.
 */
data class InvitationRequest(
    val inviteeMail: String,
    val groupId: Long? = null
)
