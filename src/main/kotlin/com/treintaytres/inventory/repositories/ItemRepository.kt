package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.Item
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface ItemRepository: JpaRepository<Item, Long> {

    @Query(value = "SELECT nextval('public.serial_code_seq')", nativeQuery = true)
    fun nextSerialCode(): Long

    @Query("select distinct item from Item item")
    fun getAll(): List<Item>

    @Query("select distinct item from Item item where item.name like concat('%', :value, '%') or concat(item.category.code, '-', cast(item.serialCode as string)) like concat('%', :value, '%')")
    fun findItemByNameOrCode(value: String): List<Item>

}
