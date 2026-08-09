package com.treintaytres.inventory.repositories

import com.treintaytres.inventory.models.Category
import org.springframework.data.jpa.repository.JpaRepository

interface CategoryRepository: JpaRepository<Category, Long> {
    fun existsCategoryByCode(code: String) : Boolean
    fun removeById(id: Long): Category?

}