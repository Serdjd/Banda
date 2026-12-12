package com.treintaytres.inventory.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.treintaytres.inventory.models.Category
import com.treintaytres.inventory.models.Instrument
import com.treintaytres.inventory.models.Item
import com.treintaytres.inventory.models.ItemCategory
import com.treintaytres.inventory.models.ItemHistory
import com.treintaytres.inventory.models.ItemHistoryAction
import com.treintaytres.inventory.models.ItemStatus
import com.treintaytres.inventory.models.Uniform
import com.treintaytres.inventory.repositories.CategoryRepository
import com.treintaytres.inventory.repositories.ItemAssignmentRepository
import com.treintaytres.inventory.repositories.ItemHistoryRepository
import com.treintaytres.inventory.repositories.ItemRepository
import com.treintaytres.inventory.repositories.ItemStatusRepository
import com.treintaytres.inventory.repositories.LocationRepository
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.inventory.services.CatalogManagementService
import com.treintaytres.inventory.services.InventoryOperationsService
import com.treintaytres.inventory.services.ItemService
import com.treintaytres.shared.repositories.TagRepository
import com.treintaytres.user.repositories.PlayedInstrumentTypeRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.http.MediaType
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.time.Instant
import java.util.Optional

/**
 * S5: an item status is answered exactly as stored — upper case — on every status-bearing
 * response, and a history action follows the same rule. `GET /statuses` already answered the
 * stored spelling and must keep doing so, because the three surfaces have to agree.
 *
 * The routes run against the real services over mocked repositories, so the assertions read the
 * JSON the QA client saw.
 */
class ItemStatusSpellingContractTest {

    // Kotlin default arguments and `java.time` support, as the application itself is configured.
    private val mapper: ObjectMapper = Jackson2ObjectMapperBuilder.json().build()
    private val converter = MappingJackson2HttpMessageConverter().apply { objectMapper = mapper }

    private val clarinets = Category().apply {
        id = 4L
        code = "CL"
        name = "Clarinets"
        type = ItemCategory.INSTRUMENT
        active = true
    }
    private val uniforms = Category().apply {
        id = 5L
        code = "UN"
        name = "Uniforms"
        type = ItemCategory.UNIFORM
        active = true
    }
    private val available = ItemStatus().apply { id = 1L; name = "AVAILABLE" }
    private val assigned = ItemStatus().apply { id = 2L; name = "ASSIGNED" }
    private val maintenance = ItemStatus().apply { id = 3L; name = "MAINTENANCE" }

    private val items = Mockito.mock(ItemRepository::class.java)
    private val categories = Mockito.mock(CategoryRepository::class.java)
    private val statuses = Mockito.mock(ItemStatusRepository::class.java)
    private val history = Mockito.mock(ItemHistoryRepository::class.java)
    private val assignments = Mockito.mock(ItemAssignmentRepository::class.java)
    private val locations = Mockito.mock(LocationRepository::class.java)

    private val itemService = ItemService(items, categories, statuses, locations, Mockito.mock(TagRepository::class.java))
    private val operations = InventoryOperationsService(
        items,
        assignments,
        Mockito.mock(PersonRepository::class.java),
        statuses,
        locations,
        history
    )
    private val catalogService = CatalogManagementService(
        locations,
        statuses,
        Mockito.mock(TagRepository::class.java),
        Mockito.mock(PlayedInstrumentTypeRepository::class.java),
        Mockito.mock(PersonRepository::class.java)
    )

    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(
            ItemController(itemService, operations),
            CatalogController(catalogService)
        )
        .setMessageConverters(converter)
        .build()

    @Test
    fun `the items list answers the stored status spelling`() {
        Mockito.`when`(items.getAll())
            .thenReturn(listOf(instrument(22L, available), instrument(23L, assigned), uniform(25L, maintenance)))

        val body = body(mockMvc.perform(get("/items")).andReturn().response.contentAsString)

        assertEquals(listOf("AVAILABLE", "ASSIGNED", "MAINTENANCE"), body.map { it["status"].asText() })
    }

    @Test
    fun `a single item answers the stored status spelling`() {
        Mockito.`when`(items.findById(22L)).thenReturn(Optional.of(instrument(22L, available)))

        val body = body(mockMvc.perform(get("/items/22")).andReturn().response.contentAsString)

        assertEquals("AVAILABLE", body["status"].asText())
    }

    @Test
    fun `both creation responses answer the stored status spelling`() {
        Mockito.`when`(categories.findById(4L)).thenReturn(Optional.of(clarinets))
        Mockito.`when`(categories.findById(5L)).thenReturn(Optional.of(uniforms))
        Mockito.`when`(statuses.findByNameAndActiveTrue("AVAILABLE")).thenReturn(available)
        Mockito.`when`(items.nextSerialCode()).thenReturn(103L, 104L)
        Mockito.`when`(items.save(Mockito.any(Instrument::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Instrument>(0).apply { id = 22L } }
        Mockito.`when`(items.save(Mockito.any(Uniform::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Uniform>(0).apply { id = 25L } }
        Mockito.`when`(items.findById(22L)).thenReturn(Optional.of(instrument(22L, available)))
        Mockito.`when`(items.findById(25L)).thenReturn(Optional.of(uniform(25L, available)))

        val instrumentCreation = mockMvc.perform(
            post("/items/instruments")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"categoryId":4,"name":"Clarinet","brand":"Example"}""")
        ).andReturn().response
        val uniformCreation = mockMvc.perform(
            post("/items/uniforms")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"categoryId":5,"name":"Jacket","size":"3XL"}""")
        ).andReturn().response

        assertEquals(201, instrumentCreation.status)
        assertEquals("AVAILABLE", body(instrumentCreation.contentAsString)["status"].asText())
        assertEquals(201, uniformCreation.status)
        assertEquals("AVAILABLE", body(uniformCreation.contentAsString)["status"].asText())
    }

    @Test
    fun `both update responses answer the stored status spelling`() {
        Mockito.`when`(items.lockById(22L)).thenReturn(22L)
        Mockito.`when`(items.lockById(25L)).thenReturn(25L)
        Mockito.`when`(items.findById(22L)).thenReturn(Optional.of(instrument(22L, available)))
        Mockito.`when`(items.findById(25L)).thenReturn(Optional.of(uniform(25L, available)))
        Mockito.`when`(categories.findById(4L)).thenReturn(Optional.of(clarinets))
        Mockito.`when`(categories.findById(5L)).thenReturn(Optional.of(uniforms))
        Mockito.`when`(items.save(Mockito.any(Item::class.java)))
            .thenAnswer { invocation -> invocation.getArgument<Item>(0) }

        val instrumentUpdate = mockMvc.perform(
            put("/items/22")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Clarinet","categoryId":4,"brand":"Example"}""")
        ).andReturn().response
        val uniformUpdate = mockMvc.perform(
            put("/items/25")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Jacket","categoryId":5,"size":"3XL"}""")
        ).andReturn().response

        assertEquals(200, instrumentUpdate.status)
        assertEquals("AVAILABLE", body(instrumentUpdate.contentAsString)["status"].asText())
        assertEquals(200, uniformUpdate.status)
        assertEquals("AVAILABLE", body(uniformUpdate.contentAsString)["status"].asText())
    }

    @Test
    fun `the history answers upper case actions`() {
        Mockito.`when`(items.findById(22L)).thenReturn(Optional.of(instrument(22L, available)))
        Mockito.`when`(history.findByItem_IdOrderByChangedAtDesc(22L)).thenReturn(
            listOf(
                ItemHistory().apply {
                    id = 31L
                    item = instrument(22L, available)
                    action = ItemHistoryAction.STATUS_CHANGED
                    changedAt = Instant.parse("2026-12-10T11:00:00Z")
                    status = available
                },
                ItemHistory().apply {
                    id = 30L
                    item = instrument(22L, available)
                    action = ItemHistoryAction.ASSIGNED
                    changedAt = Instant.parse("2026-12-10T10:00:00Z")
                    status = assigned
                }
            )
        )

        val body = body(mockMvc.perform(get("/items/22/history")).andReturn().response.contentAsString)

        assertEquals(listOf("STATUS_CHANGED", "ASSIGNED"), body.map { it["action"].asText() })
        assertEquals(listOf("AVAILABLE", "ASSIGNED"), body.map { it["status"].asText() })
    }

    @Test
    fun `the statuses catalog keeps the stored spelling`() {
        Mockito.`when`(statuses.findAll()).thenReturn(listOf(available, assigned, maintenance))

        val body = body(mockMvc.perform(get("/statuses")).andReturn().response.contentAsString)

        assertEquals(listOf("AVAILABLE", "ASSIGNED", "MAINTENANCE"), body.map { it["name"].asText() })
    }

    private fun instrument(id: Long, status: ItemStatus) = Instrument().apply {
        this.id = id
        name = "Clarinet"
        brand = "Example"
        serialCode = 103L
        category = clarinets
        this.status = status
    }

    private fun uniform(id: Long, status: ItemStatus) = Uniform().apply {
        this.id = id
        name = "Jacket"
        size = "3XL"
        serialCode = 104L
        category = uniforms
        this.status = status
    }

    private fun body(json: String): JsonNode = mapper.readTree(json)
}
