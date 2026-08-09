package com.treintaytres.inventory.models

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import org.hibernate.Hibernate
import java.io.Serializable
import java.util.Objects

@Embeddable
open class PersonInstrumentId : Serializable {
    @Column(name = "person_id", nullable = false)
    open var personId: Long = 0L

    @Column(name = "item_id", nullable = false)
    open var itemId: Long = 0L

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other == null || Hibernate.getClass(this) != Hibernate.getClass(other)) return false

        other as PersonInstrumentId

        return personId == other.personId &&
                itemId == other.itemId
    }

    override fun hashCode(): Int = Objects.hash(personId, itemId)

    companion object {
        private const val serialVersionUID = 0L
    }
}