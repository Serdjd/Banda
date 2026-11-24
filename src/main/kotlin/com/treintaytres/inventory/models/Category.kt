package com.treintaytres.inventory.models

import com.treintaytres.shared.types.EnumBdType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.SequenceGenerator
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.hibernate.annotations.Type

@Entity
@Table(name = "category")
class Category {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "category_id_gen")
    @SequenceGenerator(name = "category_id_gen", sequenceName = "category_id_seq", allocationSize = 1)
    @Column(name = "id", nullable = false)
    var id: Long = 0

    @Column(name = "code", nullable = false, length = Integer.MAX_VALUE)
    var code: String = ""

    @Column(name = "name", nullable = false, length = Integer.MAX_VALUE)
    var name: String = ""

    @Enumerated(EnumType.STRING)
    @Type(EnumBdType.ItemCategoryType::class)
    @Column(name = "type", nullable = false, updatable = false, columnDefinition = "item_category_type")
    lateinit var type: ItemCategory

    @Column(name = "active", nullable = false)
    var active: Boolean = true
}
