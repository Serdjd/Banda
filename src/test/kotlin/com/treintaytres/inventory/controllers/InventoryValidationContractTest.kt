package com.treintaytres.inventory.controllers

import com.fasterxml.jackson.databind.ObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.inventory.models.Category
import com.treintaytres.inventory.models.Item
import com.treintaytres.inventory.models.ItemCategory
import com.treintaytres.inventory.repositories.CategoryRepository
import com.treintaytres.inventory.repositories.ItemRepository
import com.treintaytres.inventory.repositories.ItemStatusRepository
import com.treintaytres.inventory.repositories.PersonRepository
import com.treintaytres.inventory.services.InventoryOperationsService
import com.treintaytres.inventory.services.ItemService
import com.treintaytres.inventory.services.PersonService
import com.treintaytres.shared.repositories.TagRepository
import com.treintaytres.user.models.Group
import com.treintaytres.user.models.Person
import com.treintaytres.user.repositories.GroupRepository
import com.treintaytres.user.repositories.PlayedInstrumentTypeRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.http.MediaType
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.util.Optional

/**
 * S1/S3 at the wire: `require(...)` is validation, so a rejection created by the inventory and
 * people services answers 400 as `application/problem+json` with the service message as `detail`,
 * and the rejected input stores nothing.
 *
 * The controllers are wired to the real services over mocked repositories, so the assertion
 * covers the whole path the QA client took: route, service, `require`, advice, body.
 */
class InventoryValidationContractTest {

    // The application's own mapper settings: Kotlin default arguments, Java time and the
    // flattened problem `description` all come from `Jackson2ObjectMapperBuilder`.
    private val mapper: ObjectMapper = Jackson2ObjectMapperBuilder.json().build()
    private val converter = MappingJackson2HttpMessageConverter().apply { objectMapper = mapper }

    private val clarinets = Category().apply {
        id = 4L
        code = "CL"
        name = "Clarinets"
        type = ItemCategory.INSTRUMENT
        active = true
    }
    private val categories = Mockito.mock(CategoryRepository::class.java)
    private val statuses = Mockito.mock(ItemStatusRepository::class.java)
    private val items = Mockito.mock(ItemRepository::class.java)
    private val itemService = ItemService(items, categories, statuses)

    private val people = Mockito.mock(PersonRepository::class.java)
    private val groups = Mockito.mock(GroupRepository::class.java)
    private val personService = PersonService(
        people,
        groups,
        Mockito.mock(TagRepository::class.java),
        Mockito.mock(PlayedInstrumentTypeRepository::class.java)
    )

    private val mockMvc: MockMvc = MockMvcBuilders
        .standaloneSetup(
            ItemController(itemService, Mockito.mock(InventoryOperationsService::class.java)),
            PersonController(personService)
        )
        .setControllerAdvice(GlobalExceptionHandler())
        .setMessageConverters(converter)
        .build()

    @Test
    fun `a blank instrument name answers 400 with the service message and stores nothing`() {
        Mockito.`when`(categories.findById(4L)).thenReturn(Optional.of(clarinets))

        val result = mockMvc.perform(
            post("/items/instruments")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"categoryId":4,"name":"   ","brand":"Example"}""")
        ).andReturn()

        assertInvalidRequest(result, "Instrument name must not be blank")
        Mockito.verify(items, Mockito.never()).nextSerialCode()
        Mockito.verify(items, Mockito.never()).save(Mockito.any(Item::class.java))
    }

    @Test
    fun `a blank person phone answers 400 naming the field and stores nothing`() {
        Mockito.`when`(groups.findById(3L)).thenReturn(Optional.of(Group().apply { id = 3L; name = "Winds" }))

        val result = mockMvc.perform(
            post("/people")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"fullName":"New Musician","groupId":3,"phone":""}""")
        ).andReturn()

        assertInvalidRequest(result, "Person phone must not be blank")
        Mockito.verify(people, Mockito.never()).save(Mockito.any(Person::class.java))
    }

    @Test
    fun `an inactive group answers 400 naming the field and stores nothing`() {
        Mockito.`when`(groups.findById(3L))
            .thenReturn(Optional.of(Group().apply { id = 3L; name = "Old section"; active = false }))

        val result = mockMvc.perform(
            post("/people")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"fullName":"New Musician","groupId":3,"phone":"1234567890"}""")
        ).andReturn()

        assertInvalidRequest(result, "Person group must be active")
        Mockito.verify(people, Mockito.never()).save(Mockito.any(Person::class.java))
    }

    private fun assertInvalidRequest(result: MvcResult, detail: String) {
        assertEquals(400, result.response.status, "body was " + result.response.contentAsString)
        assertEquals("application/problem+json", result.response.contentType)
        val body = mapper.readTree(result.response.contentAsString)
        assertEquals(detail, body["detail"].asText(), "body was " + body)
        assertEquals(
            "The request is not valid",
            body["description"]?.asText(),
            "body was " + body
        )
    }
}
