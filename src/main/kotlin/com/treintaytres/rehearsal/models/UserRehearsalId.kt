package com.treintaytres.rehearsal.models

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import org.hibernate.Hibernate
import java.io.Serializable
import java.util.*

@Embeddable
open class UserRehearsalId : Serializable {
    @Column(name = "id_user", nullable = false)
    open var userId: Long? = null

    @Column(name = "id_ensayo", nullable = false)
    open var rehearsalId: Long? = null
    override fun hashCode(): Int = Objects.hash(userId, rehearsalId)
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || Hibernate.getClass(this) != Hibernate.getClass(other)) return false

        other as UserRehearsalId

        return userId == other.userId && rehearsalId == other.rehearsalId
    }

    companion object {
        private const val serialVersionUID = 0L
    }
}