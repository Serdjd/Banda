package com.treintaytres.user.models

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.SequenceGenerator
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.OneToMany
import jakarta.persistence.FetchType
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToOne
import jakarta.persistence.Table

@Entity
@Table(name = "\"group\"")
class Group {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "group_id_gen")
    @SequenceGenerator(name = "group_id_gen", sequenceName = "group_id_seq", allocationSize = 1)
    @Column(name = "id", nullable = false)
    var id: Long = 0L

    @Column(name = "name", nullable = false, length = 30)
    lateinit var name: String

    @Column(name = "active", nullable = false)
    var active: Boolean = true

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "leader_user_id", unique = true)
    var leader: User? = null

    @OneToMany(mappedBy = "group")
    var people: MutableSet<Person> = mutableSetOf()
}
