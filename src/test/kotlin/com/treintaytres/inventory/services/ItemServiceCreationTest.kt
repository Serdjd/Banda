package com.treintaytres.inventory.services

import com.treintaytres.inventory.dtos.InstrumentCreationDto
import com.treintaytres.inventory.dtos.InstrumentUpdateRequest
import com.treintaytres.inventory.dtos.UniformCreationDto
import com.treintaytres.inventory.dtos.UniformUpdateRequest
import com.treintaytres.inventory.models.Category
import com.treintaytres.inventory.models.Instrument
import com.treintaytres.inventory.models.Location
import com.treintaytres.inventory.models.ItemCategory
import com.treintaytres.inventory.models.Uniform
import com.treintaytres.inventory.repositories.CategoryRepository
import com.treintaytres.inventory.repositories.ItemRepository
import com.treintaytres.inventory.repositories.InstrumentRepository
import com.treintaytres.inventory.repositories.UniformRepository
import com.treintaytres.inventory.models.ItemStatus
import com.treintaytres.inventory.repositories.ItemStatusRepository
import com.treintaytres.inventory.repositories.LocationRepository
import com.treintaytres.shared.models.Tag
import com.treintaytres.shared.repositories.TagRepository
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
    fun `instrument creation rejects a blank brand before allocating a serial`() {
        val category = Category().apply {
            id = 4L
            code = "CL"
            name = "Clarinets"
            type = ItemCategory.INSTRUMENT
        }
        val categories = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categories.findById(4L)).thenReturn(Optional.of(category))
        val statuses = Mockito.mock(ItemStatusRepository::class.java)
        val items = Mockito.mock(ItemRepository::class.java)

        assertThrows(IllegalArgumentException::class.java) {
            ItemService(items, categories, statuses).addInstrument(InstrumentCreationDto(4L, "Clarinet", "  "))
        }
        Mockito.verify(items, Mockito.never()).nextSerialCode()
        Mockito.verify(items, Mockito.never()).save(Mockito.any(Instrument::class.java))
    }

    @Test
    fun `new uniform gets a global serial and accepts a valid text size`() {
        val category = Category().apply {
            id = 5L
            code = "UN"
            name = "Uniforms"
            type = ItemCategory.UNIFORM
        }
        val categories = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categories.findById(5L)).thenReturn(Optional.of(category))
        val available = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
        val statuses = Mockito.mock(ItemStatusRepository::class.java)
        Mockito.`when`(statuses.findByNameAndActiveTrue("AVAILABLE")).thenReturn(available)
        val items = Mockito.mock(ItemRepository::class.java)
        Mockito.`when`(items.nextSerialCode()).thenReturn(104L)
        Mockito.`when`(items.save(Mockito.any(Uniform::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Uniform>(0) }

        val response = ItemService(items, categories, statuses)
            .addUniform(UniformCreationDto(5L, "Jacket", "3XL"))
        val captor = ArgumentCaptor.forClass(Uniform::class.java)
        Mockito.verify(items).save(captor.capture())

        assertEquals(104L, captor.value.serialCode)
        assertEquals("3XL", captor.value.size)
        assertEquals("UN-104", response.code)
    }

    @Test
    fun `uniform creation rejects non-universal sizes before allocating a serial`() {
        val category = Category().apply {
            id = 5L
            code = "UN"
            name = "Uniforms"
            type = ItemCategory.UNIFORM
        }
        val categories = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categories.findById(5L)).thenReturn(Optional.of(category))
        val items = Mockito.mock(ItemRepository::class.java)

        assertThrows(IllegalArgumentException::class.java) {
            ItemService(items, categories, Mockito.mock(ItemStatusRepository::class.java))
                .addUniform(UniformCreationDto(5L, "Jacket", "44"))
        }
        Mockito.verify(items, Mockito.never()).nextSerialCode()
    }

    @Test
    fun `instrument updates keep generated serial and derive code from current category`() {
        val oldCategory = Category().apply {
            id = 4L
            code = "CL"
            name = "Clarinets"
            type = ItemCategory.INSTRUMENT
        }
        val newCategory = Category().apply {
            id = 6L
            code = "BC"
            name = "Bass clarinets"
            type = ItemCategory.INSTRUMENT
        }
        val instrument = Instrument().apply {
            id = 22L
            serialCode = 103L
            name = "Clarinet"
            brand = "Example"
            category = oldCategory
            status = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
        }
        val items = Mockito.mock(ItemRepository::class.java)
        val lockedItems = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(lockedItems.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        Mockito.`when`(lockedItems.save(instrument)).thenReturn(instrument)
        val categories = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categories.findById(6L)).thenReturn(Optional.of(newCategory))

        val response = ItemService(
            items,
            categories,
            Mockito.mock(ItemStatusRepository::class.java),
            instrumentRepository = lockedItems
        )
            .updateInstrument(22L, InstrumentUpdateRequest("Bass clarinet", "New brand", 6L))

        assertEquals(103L, instrument.serialCode)
        assertEquals("BC-103", response.code)
        assertEquals("Bass clarinets", response.category)
    }

    @Test
    fun `instrument update validates and persists active location and shared tags`() {
        val category = Category().apply {
            id = 6L
            code = "BC"
            name = "Bass clarinets"
            type = ItemCategory.INSTRUMENT
        }
        val instrument = Instrument().apply {
            id = 22L
            serialCode = 103L
            name = "Clarinet"
            brand = "Example"
            this.category = category
            status = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
        }
        val location = Location().apply { id = 5L; name = "Storage" }
        val tag = Tag().apply { id = 7L; name = "Fragile" }
        val items = Mockito.mock(ItemRepository::class.java)
        val lockedItems = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(lockedItems.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        Mockito.`when`(lockedItems.save(instrument)).thenReturn(instrument)
        val categories = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categories.findById(6L)).thenReturn(Optional.of(category))
        val locations = Mockito.mock(LocationRepository::class.java)
        Mockito.`when`(locations.findById(5L)).thenReturn(Optional.of(location))
        val tags = Mockito.mock(TagRepository::class.java)
        Mockito.`when`(tags.findAllById(setOf(7L))).thenReturn(listOf(tag))
        val operations = Mockito.mock(InventoryOperationsService::class.java)

        val response = ItemService(
            items,
            categories,
            Mockito.mock(ItemStatusRepository::class.java),
            locations,
            tags,
            operations,
            lockedItems
        ).updateInstrument(22L, InstrumentUpdateRequest("Bass clarinet", "New brand", 6L, 5L, setOf(7L)))

        assertEquals(listOf("Fragile"), response.tags.map { it.name })
        assertEquals(103L, instrument.serialCode)
        Mockito.verify(operations).changeInstrumentLocation(22L, 5L)
    }

    @Test
    fun `item edits preserve already referenced catalog entries after deactivation`() {
        val inactiveCategory = Category().apply {
            id = 6L
            code = "BC"
            name = "Bass clarinets"
            type = ItemCategory.INSTRUMENT
            active = false
        }
        val inactiveLocation = Location().apply { id = 5L; name = "Old storage"; active = false }
        val inactiveTag = Tag().apply { id = 7L; name = "Legacy"; active = false }
        val instrument = Instrument().apply {
            id = 22L
            serialCode = 103L
            name = "Clarinet"
            brand = "Example"
            category = inactiveCategory
            location = inactiveLocation
            tags = mutableSetOf(inactiveTag)
            status = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
        }
        val items = Mockito.mock(ItemRepository::class.java)
        val lockedItems = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(lockedItems.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        Mockito.`when`(lockedItems.save(instrument)).thenReturn(instrument)
        val categories = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categories.findById(6L)).thenReturn(Optional.of(inactiveCategory))
        val locations = Mockito.mock(LocationRepository::class.java)
        Mockito.`when`(locations.findById(5L)).thenReturn(Optional.of(inactiveLocation))
        val tags = Mockito.mock(TagRepository::class.java)
        Mockito.`when`(tags.findAllById(setOf(7L))).thenReturn(listOf(inactiveTag))

        val response = ItemService(
            items,
            categories,
            Mockito.mock(ItemStatusRepository::class.java),
            locations,
            tags,
            instrumentRepository = lockedItems
        ).updateInstrument(22L, InstrumentUpdateRequest("Clarinet renamed", "Example", 6L, 5L, setOf(7L)))

        assertEquals(6L, response.categoryId)
        assertEquals(5L, response.locationId)
        assertEquals(listOf(7L), response.tags.map { it.id })
    }

    @Test
    fun `explicit null location in item update delegates a history-recorded location clear`() {
        val category = Category().apply {
            id = 6L
            code = "BC"
            name = "Bass clarinets"
            type = ItemCategory.INSTRUMENT
        }
        val currentLocation = Location().apply { id = 5L; name = "Storage" }
        val instrument = Instrument().apply {
            id = 22L
            serialCode = 103L
            name = "Bass clarinet"
            brand = "Example"
            this.category = category
            location = currentLocation
            status = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
        }
        val items = Mockito.mock(ItemRepository::class.java)
        val lockedItems = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(lockedItems.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        Mockito.`when`(lockedItems.save(instrument)).thenReturn(instrument)
        val categories = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categories.findById(6L)).thenReturn(Optional.of(category))
        val operations = Mockito.mock(InventoryOperationsService::class.java)

        ItemService(
            items,
            categories,
            Mockito.mock(ItemStatusRepository::class.java),
            Mockito.mock(LocationRepository::class.java),
            Mockito.mock(TagRepository::class.java),
            operations,
            lockedItems
        ).updateInstrument(22L, InstrumentUpdateRequest("Bass clarinet", "Example", 6L, locationId = null))

        Mockito.verify(operations).changeInstrumentLocation(22L, null)
    }

    @Test
    fun `instrument updates acquire a row lock before inspecting the current location`() {
        val category = Category().apply {
            id = 6L
            code = "BC"
            name = "Bass clarinets"
            type = ItemCategory.INSTRUMENT
        }
        val location = Location().apply { id = 5L; name = "Storage" }
        val instrument = Instrument().apply {
            id = 22L
            serialCode = 103L
            name = "Bass clarinet"
            brand = "Example"
            this.category = category
            this.location = location
            status = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
        }
        val items = Mockito.mock(ItemRepository::class.java)
        val categories = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categories.findById(6L)).thenReturn(Optional.of(category))
        val lockedItems = Mockito.mock(InstrumentRepository::class.java)
        Mockito.`when`(lockedItems.findByIdForUpdate(22L)).thenReturn(Optional.of(instrument))
        Mockito.`when`(lockedItems.save(instrument)).thenReturn(instrument)

        ItemService(
            items,
            categories,
            Mockito.mock(ItemStatusRepository::class.java),
            Mockito.mock(LocationRepository::class.java),
            Mockito.mock(TagRepository::class.java),
            Mockito.mock(InventoryOperationsService::class.java),
            lockedItems
        ).updateInstrument(22L, InstrumentUpdateRequest("Bass clarinet", "Example", 6L, 5L))

        Mockito.verify(lockedItems).findByIdForUpdate(22L)
    }

    @Test
    fun `uniform updates acquire a row lock before modifying the item`() {
        val category = Category().apply {
            id = 5L
            code = "UN"
            name = "Uniforms"
            type = ItemCategory.UNIFORM
        }
        val uniform = Uniform().apply {
            id = 25L
            serialCode = 104L
            name = "Jacket"
            size = "3XL"
            this.category = category
            status = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
        }
        val categories = Mockito.mock(CategoryRepository::class.java)
        Mockito.`when`(categories.findById(5L)).thenReturn(Optional.of(category))
        val lockedUniforms = Mockito.mock(UniformRepository::class.java)
        Mockito.`when`(lockedUniforms.findByIdForUpdate(25L)).thenReturn(Optional.of(uniform))
        Mockito.`when`(lockedUniforms.save(uniform)).thenReturn(uniform)

        ItemService(
            Mockito.mock(ItemRepository::class.java),
            categories,
            Mockito.mock(ItemStatusRepository::class.java),
            uniformRepository = lockedUniforms
        ).updateUniform(25L, UniformUpdateRequest("Jacket", "4XL", 5L))

        Mockito.verify(lockedUniforms).findByIdForUpdate(25L)
        assertEquals(104L, uniform.serialCode)
        assertEquals("4XL", uniform.size)
    }

    @Test
    fun `uniform inventory projection maps type and status to frontend values`() {
        val uniform = Uniform().apply {
            id = 25L
            name = "Jacket"
            size = "3XL"
            serialCode = 104L
            category = Category().apply {
                id = 5L
                code = "UN"
                name = "Uniforms"
                type = ItemCategory.UNIFORM
            }
            status = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
        }
        val items = Mockito.mock(ItemRepository::class.java)
        Mockito.`when`(items.getAll()).thenReturn(listOf(uniform))

        val response = ItemService(
            items,
            Mockito.mock(CategoryRepository::class.java),
            Mockito.mock(ItemStatusRepository::class.java)
        ).listUniforms().single()

        assertEquals("costume", response.itemType)
        assertEquals("available", response.status)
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
