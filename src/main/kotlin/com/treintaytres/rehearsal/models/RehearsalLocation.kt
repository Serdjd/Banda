package com.treintaytres.rehearsal.models

import com.treintaytres.shared.types.PgPointUserType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Type
import org.postgresql.geometric.PGpoint

/**
 * A venue a rehearsal can be held at.
 *
 * This is not `inventory.models.Location`: that catalog says where an item is stored and has no
 * coordinates, and mixing the two would put a rehearsal venue in the item picker and an item
 * shelf in the rehearsal picker. Same reason the two tables never share a row.
 *
 * `point` is optional. A venue known only by name is still a venue, and the client opens the map
 * app only when there is a point to open it at.
 */
@Entity
@Table(name = "rehearsal_location")
class RehearsalLocation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    var id: Long? = null

    @Column(name = "name", nullable = false, unique = true, length = 255)
    lateinit var name: String

    @Type(PgPointUserType::class)
    @Column(name = "point", columnDefinition = "point")
    var point: PGpoint? = null

    @Column(name = "active", nullable = false)
    var active: Boolean = true
}
