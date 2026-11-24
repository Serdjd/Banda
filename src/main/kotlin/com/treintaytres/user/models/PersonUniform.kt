package com.treintaytres.user.models

import com.treintaytres.inventory.models.Uniform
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
@Table(name = "person_uniform")
open class PersonUniform {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    open var id: Long? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "person_id")
    lateinit var person: Person

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "item_id")
    lateinit var uniform: Uniform

    @ColumnDefault("now()")
    @Column(name = "assigned_at", nullable = false)
    open var assignedAt: Instant = Instant.now()

    @Column(name = "returned_at")
    open var returnedAt: Instant? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_by")
    open var assignedBy: Person? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_by_user_id")
    open var assignedByUser: User? = null
}
