package com.treintaytres.inventory.models

import com.treintaytres.user.models.Person
import jakarta.persistence.Column
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.MapsId
import jakarta.persistence.Table
import org.hibernate.annotations.ColumnDefault
import java.time.Instant
import java.time.OffsetDateTime

@Entity
@Table(name = "person_instrument")
open class PersonInstrument {
    @EmbeddedId
    lateinit var id: PersonInstrumentId

    @ManyToOne(fetch = FetchType.LAZY)
    @MapsId("personId")
    @JoinColumn(name = "person_id")
    lateinit var person: Person

    @ManyToOne(fetch = FetchType.LAZY)
    @MapsId("itemId")
    @JoinColumn(name = "item_id")
    lateinit var instrument: Instrument

    @ColumnDefault("now()")
    @Column(name = "assigned_at", nullable = false)
    var assignedAt: Instant = Instant.now()

    @Column(name = "returned_at")
    var returnedAt: Instant? = null

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assigned_by", nullable = false)
    lateinit var assignedBy: Person
}