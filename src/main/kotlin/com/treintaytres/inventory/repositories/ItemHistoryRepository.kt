package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.ItemHistory
import org.springframework.data.jpa.repository.JpaRepository

interface ItemHistoryRepository : JpaRepository<ItemHistory, Long> {
    fun findByInstrument_IdOrderByChangedAtDesc(instrumentId: Long): List<ItemHistory>
    fun findByUniform_IdOrderByChangedAtDesc(uniformId: Long): List<ItemHistory>
}
