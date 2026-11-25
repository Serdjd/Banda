package com.treintaytres.auth.models

import com.treintaytres.user.models.User
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.SequenceGenerator
import jakarta.persistence.Table
import org.hibernate.annotations.ColumnDefault
import java.time.Duration
import java.time.Instant

@Entity
@Table(name = "refresh_token")
class RefreshToken {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "refresh_token_id_gen")
    @SequenceGenerator(name = "refresh_token_id_gen", sequenceName = "refresh_token_id_seq", allocationSize = 1)
    @Column(name = "id", nullable = false)
    var id: Long? = null

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    var user: User? = null

    @Column(name = "token", nullable = false)
    lateinit var token: String

    @Column(name = "user_agent", nullable = false, length = Integer.MAX_VALUE)
    lateinit var userAgent: String

    @Column(name = "ip_address", nullable = false, length = IP_ADDRESS_MAX_LENGTH)
    lateinit var ipAddress: String

    @ColumnDefault("(now() + '" + TTL_DAYS + " day'::interval)")
    @Column(name = "expired_at", nullable = false)
    var expiredAt: Instant = Instant.now().plus(TTL)

    fun isExpired(): Boolean = expiredAt.isBefore(Instant.now())

    companion object {
        /** Lifetime of a refresh token in days, renewed from scratch on every successful rotation. */
        const val TTL_DAYS = 30

        /** Lifetime of a refresh token, renewed from scratch on every successful rotation. */
        val TTL: Duration = Duration.ofDays(TTL_DAYS.toLong())

        /** Width of the `ip_address` column, so callers can bound client input to it. */
        const val IP_ADDRESS_MAX_LENGTH = 45
    }
}