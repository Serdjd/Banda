package com.treintaytres.inventory.models

import com.treintaytres.user.models.Person
import com.treintaytres.user.models.PersonUniform
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.JoinColumn
import jakarta.persistence.JoinTable
import jakarta.persistence.ManyToMany
import jakarta.persistence.OneToMany
import jakarta.persistence.Table

@Entity
@Table(name = "uniform")
open class Uniform : Item() {
    @Column(name = "size", nullable = false)
    open var size: String = ""

    @OneToMany
    @JoinColumn(name = "jacket")
    open var people: MutableSet<Person> = mutableSetOf()

    @OneToMany(mappedBy = "uniform")
    open var personUniforms: MutableSet<PersonUniform> = mutableSetOf()

    @ManyToMany
    @JoinTable(
        name = "uniform_tag",
        joinColumns = [JoinColumn(name = "uniform_id")],
        inverseJoinColumns = [JoinColumn(name = "tag_id")]
    )
    open var tags: MutableSet<com.treintaytres.shared.models.Tag> = mutableSetOf()
}
