package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.responses.InvitationResponse
import com.treintaytres.auth.dtos.responses.InvitationStatus
import com.treintaytres.auth.dtos.responses.InvitationSummaryResponse
import com.treintaytres.auth.exceptions.InvalidRequestException
import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.exceptions.TokenAlreadyUsedException
import com.treintaytres.auth.exceptions.TokenExpiredException
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.repositories.TokenRepository
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.user.repositories.GroupRepository
import com.treintaytres.user.repositories.UserRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

@Service
class TokenService(
    private val tokenRepository: TokenRepository,
    private val groupRepository: GroupRepository,
    private val userRepository: UserRepository
) {

    /**
     * Issues the one live invitation an address may have (S7).
     *
     * Owner's rule, verbatim: «que no te deje invitar a una persona que ya ha sido invitada o ya
     * tenga cuenta. Y controlalo para que no se puedan recibir dos invitaciones a la vez.» So the
     * call refuses an address that already has an account, answers the pending invitation instead
     * of storing a twin when it is for the same section, and refuses one that is pending for a
     * different section rather than silently inviting the person to the wrong place.
     *
     * S1: the section is optional. A null [groupId] stores the invitation with no group — the
     * person states their section at signup — and a pending invitation for an address is reused by
     * any request that does not name a conflicting section: a request without a section answers
     * the pending invitation whatever section it carries, and a pending invitation without a
     * section serves a request that names one, because the invitation is the address's only one.
     * Only two named sections that disagree are refused.
     *
     * Runs in a single transaction because the decision is taken under
     * `pg_advisory_xact_lock(hashtext(lower(email)))`: two administrators inviting the same person
     * at the same time serialise on the address, so the second one blocks until the first commits
     * and then finds the row it has to answer.
     *
     * A unique index on `lower(invitee_email)` would enforce the same rule without the lock, and it
     * is deliberately not used: the table already holds duplicate live invitations for one address
     * (`qa.q4.link@banda.test`, three of them), so such a migration would fail to build on live
     * data and turn a data problem into a schema problem. The advisory lock enforces the rule from
     * now on, locks nothing any other reader waits for, and leaves those historical rows untouched.
     */
    @Transactional
    fun generateToken(groupId: Long?, inviteeEmail: String): InvitationResponse {
        val user = currentUser()
        require(inviteeEmail.isNotBlank()) { "Invitee email must not be blank" }
        val recipient = inviteeEmail.trim()
        val group = groupId?.let { requestedGroupId ->
            groupRepository.findById(requestedGroupId).orElseThrow {
                EntityNotFoundException("Group with id $requestedGroupId not found")
            }.also { require(it.active) { "Inactive groups cannot receive invitations" } }
        }

        // Taken before the two reads it protects: whoever gets here second waits until the first
        // transaction has either stored its invitation or rolled back.
        tokenRepository.lockInvitationFor(recipient)

        if (userRepository.findByEmail(recipient) != null) {
            throw InvalidRequestException("An account with email $recipient already exists")
        }

        val pending = tokenRepository.findLiveInvitationsByEmail(recipient, Limit.of(1)).firstOrNull()
        if (pending != null) {
            // The same call twice answers the same invitation, field by field, and creates nothing:
            // the token is the only way to create the account, so a repeated call must not lose it.
            val pendingGroup = pending.group
            if (groupId == null || pendingGroup == null || pendingGroup.id == groupId) {
                return invitationResponse(pending)
            }

            throw InvalidRequestException(
                "An invitation for $recipient is already pending for the ${pendingGroup.name} section"
            )
        }

        val uuid = UUID.randomUUID()
        val token = Token().apply {
            this.createdBy = user
            this.token = uuid
            this.group = group
            this.inviteeEmail = recipient
        }
        return invitationResponse(tokenRepository.save(token))
    }

    /**
     * The one shape an invitation is answered with, whether it was just stored or was already
     * pending: the second call for an address has to read exactly like the first one, so both
     * branches build the answer from the row itself.
     */
    private fun invitationResponse(token: Token) = InvitationResponse(
        token = token.token,
        inviteeMail = token.inviteeEmail!!,
        groupId = token.group?.id,
        createdBy = token.createdBy.email!!,
        createdAt = token.createdAt,
        expiresAt = token.expiredAt
    )

    fun validateToken(token: UUID): Token {
        val tokens = tokenRepository.findTokenByToken(token,Limit.of(1))
        if (tokens.isEmpty()) throw InvalidTokenException()

        val token = tokens.first()
        if (token.revokedAt != null) throw InvalidTokenException()
        if (token.isExpired()) throw TokenExpiredException()
        if (token.isConsumed()) throw TokenAlreadyUsedException()
        // S1: an email-only invitation carries no group and is a valid invitation for its address.
        if (token.inviteeEmail.isNullOrBlank()) throw InvalidTokenException()

        return token
    }

    fun consumeToken(
        tokenId: Long,
        userId: Long
    ) {
        if (tokenRepository.consumeToken(tokenId, userId) != 1) {
            throw TokenAlreadyUsedException()
        }
    }

    /**
     * S1: every sent invitation with its derived state, newest first.
     */
    @Transactional(readOnly = true)
    fun listInvitations(): List<InvitationSummaryResponse> {
        val now = Instant.now()
        return tokenRepository.findAllNewestFirst().map { invitationSummary(it, now) }
    }

    /**
     * S2: withdraws an invitation that was not accepted and was not already withdrawn. An expired
     * invitation may still be revoked; the row is kept so its history is not erased.
     */
    @Transactional
    fun revokeInvitation(id: Long): InvitationSummaryResponse {
        val token = tokenRepository.findById(id).orElseThrow {
            EntityNotFoundException("Invitation with id $id not found")
        }
        if (token.usedAt != null) {
            throw InvalidRequestException("Invitation $id was already accepted and cannot be revoked")
        }
        if (token.revokedAt != null) {
            throw InvalidRequestException("Invitation $id was already revoked")
        }
        token.revokedAt = Instant.now().truncatedTo(ChronoUnit.MICROS)
        return invitationSummary(tokenRepository.save(token), Instant.now())
    }

    private fun invitationSummary(token: Token, now: Instant): InvitationSummaryResponse {
        val status = when {
            token.usedAt != null -> InvitationStatus.ACCEPTED
            token.revokedAt != null -> InvitationStatus.REVOKED
            token.expiredAt.isBefore(now) -> InvitationStatus.EXPIRED
            else -> InvitationStatus.PENDING
        }
        return InvitationSummaryResponse(
            id = token.id!!,
            token = token.token,
            inviteeMail = token.inviteeEmail,
            groupId = token.group?.id,
            groupName = token.group?.name,
            createdBy = token.createdBy.email!!,
            createdAt = token.createdAt,
            expiresAt = token.expiredAt,
            acceptedAt = token.usedAt,
            revokedAt = token.revokedAt,
            status = status
        )
    }
}
