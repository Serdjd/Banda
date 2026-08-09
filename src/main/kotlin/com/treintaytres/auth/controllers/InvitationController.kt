package com.treintaytres.auth.controllers

import com.treintaytres.auth.dtos.requests.InvitationRequest
import com.treintaytres.auth.dtos.responses.InvitationResponse
import com.treintaytres.auth.services.TokenService
import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.shared.service.MailService
import com.treintaytres.shared.utils.currentUser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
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
    fun invite(@RequestBody invitationRequest: InvitationRequest): ResponseEntity<InvitationResponse> {

        val token = tokenService.generateToken()
        val user = currentUser()
        CoroutineScope(Dispatchers.Default).launch {
            mailService.sendInvitation(
                InvitationData(
                    invitationRequest.inviteeMail,
                    user.name,
                    user.acronym(),
                    token.token.toString()
                )
            )
        }

        return ResponseEntity(token, HttpStatus.OK)
    }
}