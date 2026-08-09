package com.treintaytres.shared.service

import com.treintaytres.rehearsal.dtos.data.InvitationData

interface MailService {

    suspend fun massiveSend(emails: List<String>, subject: String, text: String)

    suspend fun send(email: String, subject: String, text: String)

    suspend fun sendInvitation(invitationData: InvitationData)

}