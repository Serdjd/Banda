package com.treintaytres.inventory.models

import com.treintaytres.shared.models.Tag
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Inheritance
import jakarta.persistence.InheritanceType
import jakarta.persistence.JoinColumn
import jakarta.persistence.JoinTable
import jakarta.persistence.ManyToMany
import jakarta.persistence.ManyToOne
import jakarta.persistence.OneToMany
import jakarta.persistence.SequenceGenerator
import jakarta.persistence.Table

/**
 * Inventory root. Joined inheritance gives every item row a real base record, so
 * history, tags and assignments can reference it once instead of per subtype.
 */
@Entity
@Table(name = "item")
@Inheritance(strategy = InheritanceType.JOINED)
abstract class Item {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "item_seq")
    @SequenceGenerator(name = "item_seq", sequenceName = "item_seq", allocationSize = 1)
    @Column(name = "id", nullable = false)
    var id: Long = 0L

    @Column(name = "name", nullable = false, length = 255)
    var name: String = ""

    @Column(name = "serial_code", nullable = false)
    var serialCode: Long = 0L

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    lateinit var category: Category

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "status_id", nullable = false)
    lateinit var status: ItemStatus

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id")
    var location: Location? = null

    @ManyToMany
    @JoinTable(
        name = "item_tag",
        joinColumns = [JoinColumn(name = "item_id")],
        inverseJoinColumns = [JoinColumn(name = "tag_id")]
    )
    var tags: MutableSet<Tag> = mutableSetOf()

    @OneToMany(mappedBy = "item")
    var assignments: MutableSet<ItemAssignment> = mutableSetOf()
}
