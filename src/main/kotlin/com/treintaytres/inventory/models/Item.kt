package com.treintaytres.inventory.models

import com.treintaytres.shared.types.EnumBdType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Inheritance
import jakarta.persistence.InheritanceType
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.SequenceGenerator
import org.hibernate.annotations.ColumnDefault
import org.hibernate.annotations.Type

@Entity
@Inheritance(strategy = InheritanceType.TABLE_PER_CLASS)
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

    @Enumerated(EnumType.STRING)
    @ColumnDefault("'AVAILABLE'")
    @Type(EnumBdType.StatusItemType::class)
    @Column(name = "status", nullable = false, columnDefinition = "status")
    var status: Status = Status.AVAILABLE
}