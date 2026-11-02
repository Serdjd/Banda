package com.treintaytres.inventory.models

import com.treintaytres.user.models.Person
import com.treintaytres.user.models.User
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.ColumnDefault
import java.time.Instant

@Entity
@Table(name = "person_instrument")
open class PersonInstrument {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    var id: Long? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "person_id")
    lateinit var person: Person

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "item_id")
    lateinit var instrument: Instrument

    @ColumnDefault("now()")
    @Column(name = "assigned_at", nullable = false)
    var assignedAt: Instant = Instant.now()

    @Column(name = "returned_at")
    var returnedAt: Instant? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_by")
    var assignedBy: Person? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_by_user_id")
    var assignedByUser: User? = null
}
