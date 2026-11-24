package com.treintaytres.inventory.models

import com.treintaytres.user.models.Person
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.OneToMany
import jakarta.persistence.PrimaryKeyJoinColumn
import jakarta.persistence.Table

@Entity
@Table(name = "item_instrument")
@PrimaryKeyJoinColumn(name = "id")
open class Instrument : Item() {

    @Column(name = "brand", nullable = false, length = 255)
    open var brand: String = ""

    @OneToMany(mappedBy = "mainInstrument")
    open var people: MutableSet<Person> = mutableSetOf()
}
