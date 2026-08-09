package com.treintaytres.inventory.models

import com.treintaytres.user.models.Person
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.Table

@Entity
@Table(name = "instrument")
open class Instrument : Item() {
    @Column(name = "brand", nullable = false, length = 255)
    open var brand: String = ""

    @OneToMany(mappedBy = "mainInstrument")
    open var people: MutableSet<Person> = mutableSetOf()

    @OneToMany
    @JoinColumn(name = "item_id")
    open var personInstruments: MutableSet<PersonInstrument> = mutableSetOf()
}