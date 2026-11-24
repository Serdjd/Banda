package com.treintaytres.inventory.models

import com.treintaytres.user.models.Person
import com.treintaytres.user.models.User
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import org.hibernate.annotations.ColumnDefault
import java.time.Instant

/**
 * One assignment cycle for any inventory item. A partial unique index on item_id
 * where returned_at is null enforces at most one active assignment per item.
 */
@Entity
@Table(name = "item_assignment")
open class ItemAssignment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    open var id: Long? = null

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_id", nullable = false)
    open lateinit var item: Item

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "person_id", nullable = false)
    open lateinit var person: Person

    @ColumnDefault("now()")
    @Column(name = "assigned_at", nullable = false)
    open var assignedAt: Instant = Instant.now()

    @Column(name = "returned_at")
    open var returnedAt: Instant? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_by_user_id")
    open var assignedByUser: User? = null
}
