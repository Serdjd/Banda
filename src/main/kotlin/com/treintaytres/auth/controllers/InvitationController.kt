package com.treintaytres.auth.controllers

import com.treintaytres.auth.dtos.requests.InvitationRequest
import com.treintaytres.auth.dtos.responses.InvitationResponse
import com.treintaytres.auth.services.TokenService
import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.shared.service.MailService
import com.treintaytres.shared.utils.currentUser
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import kotlin.coroutines.cancellation.CancellationException

@RequestMapping("/invite")
@RestController
class InvitationController(
    private val mailService: MailService,
    private val tokenService: TokenService
) {

    private val logger = LoggerFactory.getLogger(InvitationController::class.java)

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    suspend fun invite(@RequestBody invitationRequest: InvitationRequest): ResponseEntity<InvitationResponse> {
        // Only the invitation itself can make the request fail, and both failures happen before the
        // token is stored: a blank invitee is invalid input and answers the contract's 400 with its
        // `detail` (the advice maps `require`), an unknown or inactive group is a 404.
        val invitation = tokenService.generateToken(
            invitationRequest.groupId,
            invitationRequest.inviteeMail.trim()
        )

        sendInvitation(invitation)

        // S2: the row is already stored and its token is the only way to create the account, so the
        // invitation is answered even when the mail could not be sent.
        return ResponseEntity.status(HttpStatus.CREATED).body(invitation)
    }

    /**
     * Sends the invitation and never lets a delivery problem reach the client.
     *
     * A mail outage is logged with its cause — a silent catch would hide that nobody received the
     * link — and the stored token stays reachable through the answer.
     */
    private suspend fun sendInvitation(invitation: InvitationResponse) {
        try {
            val user = currentUser()
            mailService.sendInvitation(
                InvitationData(
                    inviteeMail = invitation.inviteeMail,
                    inviterName = user.name,
                    inviterAcronym = user.acronym(),
                    token = invitation.token.toString()
                )
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            logger.error(
                "The invitation for {} was stored but its email could not be sent; the invitation stays valid",
                invitation.inviteeMail,
                failure
            )
        }
    }
}
