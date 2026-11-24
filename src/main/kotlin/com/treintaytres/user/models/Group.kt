package com.treintaytres.user.models

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.OneToMany
import jakarta.persistence.Table

@Entity
@Table(name = "group")
class Group {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    var id: Long = 0L

    @Column(name = "name", nullable = false, length = 30)
    lateinit var name: String

    @Column(name = "active", nullable = false)
    var active: Boolean = true

    @OneToMany(mappedBy = "group")
    var people: MutableSet<Person> = mutableSetOf()
}
