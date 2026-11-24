package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.CategoryCreateRequest
import com.treintaytres.inventory.dtos.CategoryUpdateRequest
import com.treintaytres.inventory.models.Category
import com.treintaytres.inventory.models.ItemCategory
import com.treintaytres.inventory.repositories.CategoryRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import java.util.Optional

class CategoryServiceTest {
    @Test
    fun `category listing excludes inactive catalog entries`() {
        val active = category(1L, active = true)
        val inactive = category(2L, active = false)
        val repository = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(repository.findAll()).thenReturn(listOf(active, inactive))

        val result = CategoryService(repository).listCategories()

        assertEquals(listOf(1L), result.map { it.id })
    }

    @Test
    fun `category deletion deactivates the entry instead of deleting it`() {
        val category = category(7L, active = true)
        val repository = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(repository.findById(7L)).thenReturn(Optional.of(category))
        Mockito.`when`(repository.save(category)).thenReturn(category)

        val result = CategoryService(repository).deleteCategory(7L)

        assertEquals(7L, result.id)
        assertFalse(category.active)
        Mockito.verify(repository).save(category)
        Mockito.verify(repository, Mockito.never()).deleteById(7L)
    }

    @Test
    fun `category creation persists its immutable inventory type`() {
        val repository = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(repository.existsCategoryByCode("CL")).thenReturn(false)
        Mockito.`when`(repository.save(Mockito.any(Category::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Category>(0).apply { id = 12L } }

        val result = CategoryService(repository).createCategory(
            CategoryCreateRequest("CL", "Clarinets", ItemCategory.INSTRUMENT)
        )

        assertEquals(ItemCategory.INSTRUMENT, result.type)
        assertEquals("Clarinets", result.name)
    }

    @Test
    fun `category updates do not change its inventory type`() {
        val category = category(7L, active = true)
        val repository = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(repository.findById(7L)).thenReturn(Optional.of(category))
        Mockito.`when`(repository.save(category)).thenReturn(category)

        val result = CategoryService(repository).updateCategory(
            7L,
            CategoryUpdateRequest("CL", "Clarinets renamed")
        )

        assertEquals(ItemCategory.INSTRUMENT, result.type)
        assertEquals("Clarinets renamed", result.name)
    }

    private fun category(id: Long, active: Boolean) = Category().apply {
        this.id = id
        code = "C$id"
        name = "Category $id"
        type = ItemCategory.INSTRUMENT
        this.active = active
    }
}
