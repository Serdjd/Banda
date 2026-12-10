package com.treintaytres.rehearsal.models

import com.treintaytres.shared.types.EnumBdType
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.User
import jakarta.persistence.*
import org.hibernate.annotations.ColumnDefault
import org.hibernate.annotations.Type
import java.time.Instant
import java.time.LocalTime

@Entity
@Table(name = "ensayo")
class Rehearsal {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "ensayo_id_gen")
    @SequenceGenerator(name = "ensayo_id_gen", sequenceName = "ensayo_id_seq", allocationSize = 1)
    @Column(name = "id", nullable = false)
    var id: Long? = null

    @Column(name = "title", nullable = false, length = Integer.MAX_VALUE)
    lateinit var title: String

    @Column(name = "comment", nullable = false, length = Integer.MAX_VALUE)
    var comment: String? = null

    @Column(name = "date", nullable = false)
    lateinit var date: Instant

    /**
     * The venue this rehearsal is held at, from the rehearsal venue catalog.
     *
     * `null` means no venue, which is the permanent state of a rehearsal created before the
     * catalog existed: the legacy `ensayo.location point` column still holds its coordinates,
     * but a point has no name to turn into a venue, so nothing is fabricated from it. The
     * legacy column is not mapped any more; it is kept, and nullable, only so its data is not
     * destroyed.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id")
    var location: RehearsalLocation? = null

    @Enumerated(EnumType.STRING)
    @Type(EnumBdType.StateUserType::class)
    @Column(name = "state", nullable = false, columnDefinition = "state")
    var state: State = State.SCHEDULED

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    lateinit var createdBy: User

    @ColumnDefault("'01:00:00'")
    @Column(name = "initial_duration", nullable = false)
    var initialDuration: LocalTime = LocalTime.of(1,0)

    @Column(name = "final_duration")
    var finalDuration: LocalTime? = null

    /**
     * The sections this rehearsal was convoked over.
     *
     * Unidirectional on purpose: `ensayo_group` records what was chosen when the rehearsal was
     * created, and `Group` must not carry a back-reference to every rehearsal it was invited
     * to. A rehearsal that predates the table keeps this empty; the convocation is written at
     * creation and never derived from the invited people.
     */
    @ManyToMany
    @JoinTable(
        name = "ensayo_group",
        joinColumns = [JoinColumn(name = "ensayo_id")],
        inverseJoinColumns = [JoinColumn(name = "group_id")]
    )
    var groups: MutableSet<Group> = mutableSetOf()

    @OneToMany(
        mappedBy = "rehearsal",
        cascade = [CascadeType.REMOVE],
        orphanRemoval = true
    )
    var attendances: MutableSet<PersonRehearsal> = mutableSetOf()
}