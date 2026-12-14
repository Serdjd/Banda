package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.responses.InvitationResponse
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
    fun generateToken(groupId: Long, inviteeEmail: String): InvitationResponse {
        val user = currentUser()
        require(inviteeEmail.isNotBlank()) { "Invitee email must not be blank" }
        val recipient = inviteeEmail.trim()
        val group = groupRepository.findById(groupId).orElseThrow {
            EntityNotFoundException("Group with id $groupId not found")
        }
        require(group.active) { "Inactive groups cannot receive invitations" }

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
            if (pending.group?.id == group.id) return invitationResponse(pending)

            val pendingSection = pending.group?.name?.let { "the $it section" }
                ?: "the section it was issued for"
            throw InvalidRequestException(
                "An invitation for $recipient is already pending for $pendingSection"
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
        groupId = requireNotNull(token.group).id,
        createdBy = token.createdBy.email!!,
        createdAt = token.createdAt,
        expiresAt = token.expiredAt
    )

    fun validateToken(token: UUID): Token {
        val tokens = tokenRepository.findTokenByToken(token,Limit.of(1))
        if (tokens.isEmpty()) throw InvalidTokenException()

        val token = tokens.first()
        if (token.isExpired()) throw TokenExpiredException()
        if (token.isConsumed()) throw TokenAlreadyUsedException()
        if (token.group == null) throw InvalidTokenException()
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
}
