package com.treintaytres.auth.services

import com.treintaytres.auth.dtos.responses.InvitationResponse
import com.treintaytres.auth.exceptions.InvalidTokenException
import com.treintaytres.auth.exceptions.TokenAlreadyUsedException
import com.treintaytres.auth.exceptions.TokenExpiredException
import com.treintaytres.auth.models.Token
import com.treintaytres.auth.repositories.TokenRepository
import com.treintaytres.shared.utils.currentUser
import com.treintaytres.user.models.Group
import com.treintaytres.user.repositories.GroupRepository
import jakarta.persistence.EntityNotFoundException
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Service
import java.util.UUID

@Service
class TokenService(
    private val tokenRepository: TokenRepository,
    private val groupRepository: GroupRepository
) {

    fun generateToken(groupId: Long, inviteeEmail: String): InvitationResponse {
        val user = currentUser()
        require(inviteeEmail.isNotBlank()) { "Invitee email must not be blank" }
        val recipient = inviteeEmail.trim()
        val group = groupRepository.findById(groupId).orElseThrow {
            EntityNotFoundException("Group with id $groupId not found")
        }
        require(group.active) { "Inactive groups cannot receive invitations" }

        val uuid = UUID.randomUUID()
        val token = Token().apply {
            this.createdBy = user
            this.token = uuid
            this.group = group
            this.inviteeEmail = recipient
        }
        val tokenSaved = tokenRepository.save(token)
        return InvitationResponse(
            token = uuid,
            inviteeMail = recipient,
            groupId = group.id,
            createdBy = user.email!!,
            createdAt = tokenSaved.createdAt,
            expiresAt = tokenSaved.expiredAt
        )
    }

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
