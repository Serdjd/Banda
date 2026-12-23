package com.treintaytres.auth.controllers

import com.treintaytres.auth.dtos.requests.InvitationRequest
import com.treintaytres.auth.dtos.responses.InvitationResponse
import com.treintaytres.auth.dtos.responses.InvitationSummaryResponse
import com.treintaytres.auth.services.TokenService
import com.treintaytres.rehearsal.dtos.data.InvitationData
import com.treintaytres.shared.service.MailService
import com.treintaytres.shared.utils.currentUser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController
import kotlin.coroutines.cancellation.CancellationException

@RestController
class InvitationController(
    private val mailService: MailService,
    private val tokenService: TokenService
) {

    private val logger = LoggerFactory.getLogger(InvitationController::class.java)

    /**
     * Issues an invitation for an address. The section is optional (S1): the invitation may ask
     * only for the email, and the person states their section at signup when they have no record.
     *
     * Deliberately **not** `suspend`: a suspending handler needs a reactive-streams `Publisher` on
     * the classpath for Spring MVC to dispatch it, and this application has no WebFlux dependency,
     * so the endpoint answered `NoClassDefFoundError: org/reactivestreams/Publisher` on every call —
     * a 500 before the method body ran. The email is sent from a coroutine the way the rehearsal
     * notifications already are, which is also what makes a delivery failure unable to reach the
     * client.
     */
    @PostMapping("/invite")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun invite(@RequestBody invitationRequest: InvitationRequest): ResponseEntity<InvitationResponse> {
        // Only the invitation itself can make the request fail, and both failures happen before the
        // token is stored: a blank invitee is invalid input and answers the contract's 400 with its
        // `detail` (the advice maps `require`), an unknown or inactive named group is a 404.
        val invitation = tokenService.generateToken(
            invitationRequest.groupId,
            invitationRequest.inviteeMail.trim()
        )

        sendInvitation(invitation)

        // S2: the row is already stored and its token is the only way to create the account, so the
        // invitation is answered even when the mail could not be sent.
        return ResponseEntity.status(HttpStatus.CREATED).body(invitation)
    }

    /** S1: every sent invitation with its derived state, newest first. */
    @GetMapping("/invites")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun listInvitations(): List<InvitationSummaryResponse> = tokenService.listInvitations()

    /** S2: undo an invitation that was not accepted; answers its summary now REVOKED. */
    @DeleteMapping("/invites/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'GROUP_LEADER')")
    fun revokeInvitation(@PathVariable id: Long): InvitationSummaryResponse =
        tokenService.revokeInvitation(id)

    /**
     * Sends the invitation and never lets a delivery problem reach the client.
     *
     * A mail outage is logged with its cause — a silent catch would hide that nobody received the
     * link — and the stored token stays reachable through the answer.
     */
    private fun sendInvitation(invitation: InvitationResponse) {
        val user = currentUser()
        val data = InvitationData(
            inviteeMail = invitation.inviteeMail,
            inviterName = user.name,
            inviterAcronym = user.acronym(),
            token = invitation.token.toString()
        )

        CoroutineScope(Dispatchers.Default).launch {
            try {
                mailService.sendInvitation(data)
            } catch (failure: Exception) {
                logger.error(
                    "The invitation for {} was stored but its email could not be sent; the invitation stays valid",
                    invitation.inviteeMail,
                    failure
                )
            }
        }
    }
}
