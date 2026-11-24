package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.InstrumentCreationDto
import com.treintaytres.inventory.models.Category
import com.treintaytres.inventory.models.Instrument
import com.treintaytres.inventory.models.ItemCategory
import com.treintaytres.inventory.models.Uniform
import com.treintaytres.inventory.repositories.CategoryRepository
import com.treintaytres.inventory.repositories.ItemRepository
import com.treintaytres.inventory.models.ItemStatus
import com.treintaytres.inventory.repositories.ItemStatusRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import java.util.Optional
import org.springframework.transaction.annotation.Transactional

class ItemServiceCreationTest {
    @Test
    fun `new instrument gets next global serial and category-prefixed code`() {
        val category = Category().apply {
            id = 4L
            code = "CL"
            name = "Clarinets"
            type = ItemCategory.INSTRUMENT
        }
        val categoryRepository = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categoryRepository.findById(4L)).thenReturn(Optional.of(category))
        val availableStatus = ItemStatus().apply {
            id = 1L
            name = "AVAILABLE"
        }
        val itemStatusRepository = Mockito.mock(ItemStatusRepository::class.java)
        Mockito.`when`(itemStatusRepository.findByNameAndActiveTrue("AVAILABLE"))
            .thenReturn(availableStatus)

        val itemRepository = Mockito.mock(ItemRepository::class.java)
        Mockito.`when`(itemRepository.nextSerialCode()).thenReturn(103L)
        Mockito.`when`(itemRepository.save(Mockito.any(Instrument::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Instrument>(0) }

        val response = ItemService(itemRepository, categoryRepository, itemStatusRepository).addInstrument(
            InstrumentCreationDto(categoryId = 4L, name = "Clarinet", brand = "Example")
        )
        val instrumentCaptor = ArgumentCaptor.forClass(Instrument::class.java)
        Mockito.verify(itemRepository).save(instrumentCaptor.capture())

        assertEquals(103L, instrumentCaptor.value.serialCode)
        assertEquals("CL-103", response.code)
        assertEquals("Clarinets", response.category)
    }

    @Test
    fun `instrument creation rejects a uniform category before allocating a serial`() {
        val category = Category().apply {
            id = 4L
            code = "UN"
            name = "Uniforms"
            type = ItemCategory.UNIFORM
        }
        val categoryRepository = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categoryRepository.findById(4L)).thenReturn(Optional.of(category))
        val itemRepository = Mockito.mock(ItemRepository::class.java)
        val itemStatusRepository = Mockito.mock(ItemStatusRepository::class.java)
        val service = ItemService(itemRepository, categoryRepository, itemStatusRepository)

        assertThrows(IllegalArgumentException::class.java) {
            service.addInstrument(InstrumentCreationDto(4L, "Clarinet", "Example"))
        }
        Mockito.verify(itemRepository, Mockito.never()).nextSerialCode()
        Mockito.verify(itemRepository, Mockito.never()).save(Mockito.any(Instrument::class.java))
    }

    @Test
    fun `instrument creation rejects an inactive category before allocating a serial`() {
        val category = Category().apply {
            id = 4L
            code = "CL"
            name = "Clarinets"
            type = ItemCategory.INSTRUMENT
            active = false
        }
        val categoryRepository = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categoryRepository.findById(4L)).thenReturn(Optional.of(category))
        val itemRepository = Mockito.mock(ItemRepository::class.java)
        val statusRepository = Mockito.mock(ItemStatusRepository::class.java)
        val service = ItemService(itemRepository, categoryRepository, statusRepository)

        assertThrows(IllegalArgumentException::class.java) {
            service.addInstrument(InstrumentCreationDto(4L, "Clarinet", "Example"))
        }
        Mockito.verify(itemRepository, Mockito.never()).nextSerialCode()
        Mockito.verify(itemRepository, Mockito.never()).save(Mockito.any(Instrument::class.java))
    }

    @Test
    fun `listing an unassigned item returns its visible code and empty assignment details`() {
        val category = Category().apply {
            code = "CL"
            name = "Clarinets"
            type = ItemCategory.INSTRUMENT
        }
        val instrument = Instrument().apply {
            id = 1L
            name = "Clarinet"
            serialCode = 103L
            brand = "Example"
            this.category = category
            status = ItemStatus().apply { name = "AVAILABLE" }
        }
        val itemRepository = Mockito.mock(ItemRepository::class.java)
        Mockito.`when`(itemRepository.getAll()).thenReturn(listOf(instrument))
        val service = ItemService(
            itemRepository,
            Mockito.mock(CategoryRepository::class.java),
            Mockito.mock(ItemStatusRepository::class.java)
        )

        val listed = service.listAll().single()

        assertEquals("CL-103", listed.code)
        assertNull(listed.assignedTo)
        assertNull(listed.assignedAt)
    }

    @Test
    fun `instrument deletion runs in a transaction`() {
        val deleteMethod = ItemService::class.java.getDeclaredMethod("deleteInstrument", Long::class.javaPrimitiveType)

        assertNotNull(deleteMethod.getAnnotation(Transactional::class.java))
    }

    @Test
    fun `inventory list projections keep lazy assignment reads in a read-only transaction`() {
        val listAll = ItemService::class.java.getDeclaredMethod("listAll")
        val search = ItemService::class.java.getDeclaredMethod("filterByNameOrCode", String::class.java)

        assertTrue(listAll.getAnnotation(Transactional::class.java).readOnly)
        assertTrue(search.getAnnotation(Transactional::class.java).readOnly)
    }

    @Test
    fun `instrument deletion refuses to remove a uniform with the same id`() {
        val uniform = Uniform().apply {
            id = 19L
            name = "Uniform"
        }
        val itemRepository = Mockito.mock(ItemRepository::class.java)
        Mockito.`when`(itemRepository.findById(19L)).thenReturn(Optional.of(uniform))
        val service = ItemService(
            itemRepository,
            Mockito.mock(CategoryRepository::class.java),
            Mockito.mock(ItemStatusRepository::class.java)
        )

        assertThrows(IllegalArgumentException::class.java) {
            service.deleteInstrument(19L)
        }
        Mockito.verify(itemRepository, Mockito.never()).delete(uniform)
    }
}
