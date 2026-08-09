package com.treintaytres.inventory.models

import com.treintaytres.user.models.Person
import com.treintaytres.user.models.PersonUniform
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.Table

@Entity
@Table(name = "uniform")
open class Uniform : Item() {
    @Column(name = "size", nullable = false)
    open var size: Int = 0

    @OneToMany
    @JoinColumn(name = "jacket")
    open var people: MutableSet<Person> = mutableSetOf()

    @OneToMany
    @JoinColumn(name = "item_id")
    open var personUniforms: MutableSet<PersonUniform> = mutableSetOf()
}