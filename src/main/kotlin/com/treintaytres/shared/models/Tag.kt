package com.treintaytres.shared.models

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table

@Entity
@Table(name = "tag")
open class Tag {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    open var id: Long = 0L

    @Column(name = "name", nullable = false, unique = true, length = 100)
    open lateinit var name: String

    @Column(name = "active", nullable = false)
    open var active: Boolean = true
}
