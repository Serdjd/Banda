package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.ItemHistory
import org.springframework.data.jpa.repository.JpaRepository

interface ItemHistoryRepository : JpaRepository<ItemHistory, Long> {
    fun findByItem_IdOrderByChangedAtDesc(itemId: Long): List<ItemHistory>
}
