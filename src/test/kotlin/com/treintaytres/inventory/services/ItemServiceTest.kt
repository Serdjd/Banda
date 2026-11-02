package com.treintaytres.inventory.services

import com.treintaytres.inventory.models.Category
import com.treintaytres.inventory.models.Instrument
import com.treintaytres.inventory.models.ItemCategory
import com.treintaytres.inventory.repositories.CategoryRepository
import com.treintaytres.inventory.repositories.ItemRepository
import com.treintaytres.inventory.models.ItemStatus
import com.treintaytres.inventory.repositories.ItemStatusRepository
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.mockito.Mockito

class ItemServiceTest {
    @Test
    fun `listing an unassigned item returns empty assignment details`() {
        val category = Category().apply {
            code = "CL"
            name = "Clarinets"
            type = ItemCategory.INSTRUMENT
        }
        val instrument = Instrument().apply {
            id = 1L
            name = "Clarinet"
            serialCode = 1L
            brand = "Example"
            this.category = category
            status = ItemStatus().apply { name = "AVAILABLE" }
        }
        val itemRepository = Mockito.mock(ItemRepository::class.java)
        Mockito.`when`(itemRepository.getAll()).thenReturn(listOf(instrument))
        val categoryRepository = Mockito.mock(CategoryRepository::class.java)
        val itemStatusRepository = Mockito.mock(ItemStatusRepository::class.java)

        val listed = ItemService(itemRepository, categoryRepository, itemStatusRepository).listAll().single()

        assertNull(listed.assignedTo)
        assertNull(listed.assignedAt)
    }
}
