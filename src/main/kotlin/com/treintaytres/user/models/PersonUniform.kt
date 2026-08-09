package com.treintaytres.user.models

import com.treintaytres.inventory.models.Instrument
import com.treintaytres.inventory.models.Uniform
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

@Entity
@Table(name = "person_uniform")
open class PersonUniform {
    @EmbeddedId
    open var id: PersonUniformId? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @MapsId("personId")
    @JoinColumn(name = "person_id")
    lateinit var person: Person

    @ManyToOne(fetch = FetchType.LAZY)
    @MapsId("itemId")
    @JoinColumn(name = "item_id")
    lateinit var uniform: Uniform

    @ColumnDefault("now()")
    @Column(name = "assigned_at", nullable = false)
    open var assignedAt: Instant = Instant.now()

    @Column(name = "returned_at")
    open var returnedAt: Instant? = null

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "assigned_by", nullable = false)
    open var assignedBy: Person? = null
}