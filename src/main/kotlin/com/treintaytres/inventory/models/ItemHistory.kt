package com.treintaytres.inventory.models

import com.treintaytres.user.models.Person
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import org.hibernate.annotations.ColumnDefault
import java.time.Instant

@Entity
@Table(name = "item_history")
open class ItemHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    open var id: Long = 0L

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instrument_id")
    open var instrument: Instrument? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uniform_id")
    open var uniform: Uniform? = null

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 32)
    open lateinit var action: ItemHistoryAction

    @ColumnDefault("now()")
    @Column(name = "changed_at", nullable = false, updatable = false)
    open var changedAt: Instant = Instant.now()

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    open var member: Person? = null

    @Column(name = "member_name", length = 255)
    open var memberName: String? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id")
    open var location: Location? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "status_id")
    open var status: ItemStatus? = null

    @Column(name = "note", columnDefinition = "text")
    open var note: String? = null
}
