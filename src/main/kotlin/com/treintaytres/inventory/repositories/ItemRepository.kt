package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.Item
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface ItemRepository: JpaRepository<Item, Long> {

    fun getAll(): List<Item>

    @Query("select distinct item from Item item where item.name like concat('%', :value, '%') or concat(item.category.code,'-',item.serialCode) like concat('%', :value, '%')")
    fun findItemByNameOrCode(value: String): List<Item>

    fun removeById(id: Long): Item?
}