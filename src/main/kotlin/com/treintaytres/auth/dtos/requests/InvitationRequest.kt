package com.treintaytres.auth.dtos.requests

data class InvitationRequest(
    val inviteeMail: String,
    val groupId: Long
)
