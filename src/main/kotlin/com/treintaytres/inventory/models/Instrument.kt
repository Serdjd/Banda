package com.treintaytres.inventory.models

import com.treintaytres.user.models.Person
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.JoinColumn
import jakarta.persistence.JoinTable
import jakarta.persistence.ManyToMany
import jakarta.persistence.OneToMany
import jakarta.persistence.Table

@Entity
@Table(name = "instrument")
open class Instrument : Item() {
    @Column(name = "brand", nullable = false, length = 255)
    open var brand: String = ""

    @OneToMany(mappedBy = "mainInstrument")
    open var people: MutableSet<Person> = mutableSetOf()

    @OneToMany(mappedBy = "instrument")
    open var personInstruments: MutableSet<PersonInstrument> = mutableSetOf()

    @ManyToMany
    @JoinTable(
        name = "instrument_tag",
        joinColumns = [JoinColumn(name = "instrument_id")],
        inverseJoinColumns = [JoinColumn(name = "tag_id")]
    )
    open var tags: MutableSet<com.treintaytres.shared.models.Tag> = mutableSetOf()
}
