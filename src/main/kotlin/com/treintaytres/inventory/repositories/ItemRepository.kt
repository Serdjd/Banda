package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.Item
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface ItemRepository : JpaRepository<Item, Long> {

    @Query(value = "SELECT nextval('public.serial_code_seq')", nativeQuery = true)
    fun nextSerialCode(): Long

    /**
     * Row lock on the base table only. A polymorphic PESSIMISTIC_WRITE against the
     * joined hierarchy makes Postgres reject FOR UPDATE on the nullable side of the
     * outer join it would generate, so the lock is issued explicitly here.
     */
    @Query(value = "SELECT id FROM item WHERE id = :id FOR UPDATE", nativeQuery = true)
    fun lockById(@Param("id") id: Long): Long?

    @Query("select distinct item from Item item")
    fun getAll(): List<Item>

    @Query("select distinct item from Item item where item.name like concat('%', :value, '%') or concat(item.category.code, '-', cast(item.serialCode as string)) like concat('%', :value, '%')")
    fun findItemByNameOrCode(value: String): List<Item>

    @Query("select distinct item from Item item where item.category.type = com.treintaytres.inventory.models.ItemCategory.INSTRUMENT")
    fun getAllInstruments(): List<Item>

    @Query("select distinct item from Item item where item.category.type = com.treintaytres.inventory.models.ItemCategory.UNIFORM")
    fun getAllUniforms(): List<Item>
}
