package com.treintaytres.auth.controllers

import com.treintaytres.auth.dtos.requests.InvitationRequest
import com.treintaytres.auth.dtos.responses.InvitationResponse
import com.treintaytres.auth.services.TokenService
import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.shared.service.MailService
import com.treintaytres.shared.utils.currentUser
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RequestMapping("/invite")
@RestController
class InvitationController(
    private val mailService: MailService,
    private val tokenService: TokenService
) {

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    suspend fun invite(@RequestBody invitationRequest: InvitationRequest): ResponseEntity<InvitationResponse> {
        return try {
            val inviteeMail = invitationRequest.inviteeMail.trim()
            val token = tokenService.generateToken(invitationRequest.groupId, inviteeMail)
            val user = currentUser()
            mailService.sendInvitation(
                InvitationData(
                    inviteeMail,
                    user.name,
                    user.acronym(),
                    token.token.toString()
                )
            )

            ResponseEntity(token, HttpStatus.OK)
        } catch (_: IllegalArgumentException) {
            ResponseEntity.badRequest().build()
        }
    }
}
