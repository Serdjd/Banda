package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.ItemStatus
import org.springframework.data.jpa.repository.JpaRepository

interface ItemStatusRepository : JpaRepository<ItemStatus, Long> {
    fun findByNameAndActiveTrue(name: String): ItemStatus?
}
