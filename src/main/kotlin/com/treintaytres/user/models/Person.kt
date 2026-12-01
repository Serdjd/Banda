package com.treintaytres.user.models

import com.treintaytres.inventory.models.ItemAssignment
import com.treintaytres.shared.models.Tag
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.SequenceGenerator
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.JoinTable
import jakarta.persistence.ManyToMany
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.OneToOne
import org.hibernate.annotations.ColumnDefault

@Entity(name = "person")
class Person {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "person_id_gen")
    @SequenceGenerator(name = "person_id_gen", sequenceName = "person_id_seq", allocationSize = 1)
    @Column(name = "id", nullable = false)
    var id: Long = 0L

    @Column(name = "fullname", nullable = false, length = Integer.MAX_VALUE)
    var fullName: String = ""

    @Column(name = "phone", nullable = false, length = 12)
    var phone: String = ""

    @ColumnDefault("false")
    @Column(name = "federated", nullable = false)
    var federated: Boolean = false

    /**
     * The member's photo, as a path relative to the configured storage root — never a URL.
     *
     * NULL is the only representation of "no photo": the profile answers with a 404 instead
     * of a placeholder, so nothing has to invent a default image.
     */
    @Column(name = "photo_url", length = Integer.MAX_VALUE)
    var photoUrl: String? = null

    /**
     * The member's primary instrument, or NULL when the member has not named one.
     *
     * A nullable foreign key on `person` is what makes "at most one primary" true by
     * construction: there is no flag on the join table to keep in sync and no partial unique
     * index to break. What the column cannot say is that the instrument is one this member
     * plays, because that pair lives in [playedInstrumentTypes]; the service enforces it on
     * write, and `V5`'s guard enforces it for the backfill.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "primary_played_instrument_type_id")
    var primaryPlayedInstrumentType: PlayedInstrumentType? = null

    @OneToOne(mappedBy = "person")
    var user: User? = null

    @OneToMany(mappedBy = "person")
    var itemAssignments: MutableSet<ItemAssignment> = mutableSetOf()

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
