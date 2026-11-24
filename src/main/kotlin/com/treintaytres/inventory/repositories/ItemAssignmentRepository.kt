package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.ItemAssignment
import org.springframework.data.jpa.repository.JpaRepository

interface ItemAssignmentRepository : JpaRepository<ItemAssignment, Long> {
    fun findByItem_IdAndReturnedAtIsNull(itemId: Long): ItemAssignment?
    fun existsByItem_IdAndReturnedAtIsNull(itemId: Long): Boolean
}
