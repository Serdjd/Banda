package com.treintaytres.inventory.models

import com.treintaytres.shared.models.CatalogEntry
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "location")
open class Location : CatalogEntry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    open override var id: Long = 0L

    @Column(name = "name", nullable = false, unique = true, length = 255)
    open override lateinit var name: String

    @Column(name = "active", nullable = false)
    open override var active: Boolean = true
}
