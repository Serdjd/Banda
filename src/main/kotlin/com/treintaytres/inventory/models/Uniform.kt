package com.treintaytres.inventory.models

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.PrimaryKeyJoinColumn
import jakarta.persistence.Table

@Entity
@Table(name = "item_uniform")
@PrimaryKeyJoinColumn(name = "id")
open class Uniform : Item() {

    @Column(name = "size", nullable = false, length = 16)
    open var size: String = ""
}
