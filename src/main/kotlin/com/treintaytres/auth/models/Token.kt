package com.treintaytres.auth.models

import com.treintaytres.user.models.User
import com.treintaytres.user.models.Group
import jakarta.persistence.*
import org.hibernate.annotations.ColumnDefault
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.*

@Entity
@Table(name = "token")
class Token {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "token_id_gen")
    @SequenceGenerator(name = "token_id_gen", sequenceName = "token_id_seq", allocationSize = 1)
    @Column(name = "id", nullable = false)
    var id: Long? = null

    @Column(name = "token", nullable = false, unique = true)
    lateinit var token: UUID

    @Column(name = "invitee_email")
    var inviteeEmail: String? = null

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_user", nullable = true)
    var user: User? = null

    @ColumnDefault("now()")
    @Column(name = "created_at", nullable = false)
    lateinit var createdAt: Instant

    @ColumnDefault("(now() + '1 day'::interval)")
    @Column(name = "expired_at", nullable = false)
    lateinit var expiredAt: Instant

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    lateinit var createdBy: User

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id")
    var group: Group? = null

    @Column(name = "used_at")
    var usedAt: Instant? = null

    @Column(name = "revoked_at")
    var revokedAt: Instant? = null

    @PrePersist
    fun prePersist() {
        // Microseconds are the precision the column has, so the invitation answered to the client
        // is the invitation that was stored. Without this the answer carries nanoseconds that
        // PostgreSQL rounds away, and the second call for a pending address — which reads the row
        // back — would answer a timestamp that differs from the first by that rounding.
        createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS)
        expiredAt = createdAt.plus(1, ChronoUnit.DAYS)
    }

    fun isConsumed(): Boolean {
        return user != null
    }

    fun isExpired() = expiredAt.isBefore(Instant.now())

    fun isRevoked() = revokedAt != null
}
