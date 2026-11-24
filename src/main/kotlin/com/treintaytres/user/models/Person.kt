package com.treintaytres.user.models

import com.treintaytres.inventory.models.Instrument
import com.treintaytres.inventory.models.PersonInstrument
import com.treintaytres.inventory.models.Uniform
import com.treintaytres.user.models.PlayedInstrumentType
import com.treintaytres.shared.models.Tag
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.ManyToMany
import jakarta.persistence.JoinTable
import jakarta.persistence.OneToMany
import jakarta.persistence.OneToOne
import org.hibernate.annotations.ColumnDefault

@Entity(name = "person")
class Person {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    var id: Long = 0L

    @Column(name = "fullname", nullable = false, length = Integer.MAX_VALUE)
    var fullName: String = ""

    @Column(name = "phone", length = 12)
    var phone: String? = null

    @ColumnDefault("false")
    @Column(name = "federated", nullable = false)
    var federated: Boolean = false

    @OneToOne(mappedBy = "person")
    var user: User? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "main_instrument")
    var mainInstrument: Instrument? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "jacket")
    var jacket: Uniform? = null

    @OneToMany(mappedBy = "person")
    var instrumentAssignments: MutableSet<PersonInstrument> = mutableSetOf()

    @OneToMany(mappedBy = "person")
    var uniformAssignments: MutableSet<PersonUniform> = mutableSetOf()

    @ManyToMany
    @JoinTable(
        name = "person_tag",
        joinColumns = [JoinColumn(name = "person_id")],
        inverseJoinColumns = [JoinColumn(name = "tag_id")]
    )
    var tags: MutableSet<Tag> = mutableSetOf()

    @ManyToMany
    @JoinTable(
        name = "person_played_instrument_type",
        joinColumns = [JoinColumn(name = "person_id")],
        inverseJoinColumns = [JoinColumn(name = "played_instrument_type_id")]
    )
    var playedInstrumentTypes: MutableSet<PlayedInstrumentType> = mutableSetOf()

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_id", nullable = false)
    lateinit var group: Group
}
