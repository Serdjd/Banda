package com.treintaytres.rehearsal.dtos.data

data class InvitationData(
    val inviteeMail: String,
    val inviterName: String,
    val inviterAcronym: String,
    val token: String,
)
