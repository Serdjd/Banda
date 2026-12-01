package com.treintaytres.rehearsal.models

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import org.hibernate.Hibernate
import java.io.Serializable
import java.util.*

/**
 * Composite key of `person_ensayo`: the member being marked and the rehearsal.
 */
@Embeddable
open class PersonRehearsalId : Serializable {
    @Column(name = "person_id", nullable = false)
    open var personId: Long? = null

    @Column(name = "ensayo_id", nullable = false)
    open var rehearsalId: Long? = null
    override fun hashCode(): Int = Objects.hash(personId, rehearsalId)
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || Hibernate.getClass(this) != Hibernate.getClass(other)) return false

        other as PersonRehearsalId

        return personId == other.personId && rehearsalId == other.rehearsalId
    }

    companion object {
        private const val serialVersionUID = 0L
    }
}
