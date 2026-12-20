package com.treintaytres.inventory.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.inventory.services.PersonService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional

/**
 * S1: `GET /people` and `GET /people/{id}` expose the member's photo path so the client can
 * decide which rows show an avatar and which fall back to initials.
 */
@SpringBootTest
@Transactional
class PersonPhotoPathEndpointTest {

    @Autowired
    private lateinit var personService: PersonService

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", GROUP_ID, "Photo Section")
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id, photo_url) VALUES (?, ?, ?, false, ?, ?)",
            PERSON_WITH_PHOTO, "Ana Con Foto", "600111111", GROUP_ID, "photos/ana.png"
        )
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id, photo_url) VALUES (?, ?, ?, false, ?, ?)",
            PERSON_WITHOUT_PHOTO, "Beto Sin Foto", "600222222", GROUP_ID, null
        )

        mvc = MockMvcBuilders.standaloneSetup(PersonController(personService))
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
    }

    @Test
    fun `the people list carries photoPath for each member and every pre-existing field`() {
        val result = mvc.perform(MockMvcRequestBuilders.get("/people")).andReturn()
        assertEquals(200, result.response.status, result.response.contentAsString)
        val people = jacksonObjectMapper().readTree(result.response.contentAsString)

        assertEquals(2, people.size(), "both seeded members are listed: $people")
        val withPhoto = people.first { it.get("id").asLong() == PERSON_WITH_PHOTO }
        val withoutPhoto = people.first { it.get("id").asLong() == PERSON_WITHOUT_PHOTO }

        assertPerson(withPhoto, "Ana Con Foto", "600111111", "photos/ana.png")
        assertPerson(withoutPhoto, "Beto Sin Foto", "600222222", null)
    }

    @Test
    fun `the person detail carries photoPath and keeps the existing fields`() {
        val withPhoto = getPerson(PERSON_WITH_PHOTO)
        assertPerson(withPhoto, "Ana Con Foto", "600111111", "photos/ana.png")

        val withoutPhoto = getPerson(PERSON_WITHOUT_PHOTO)
        assertPerson(withoutPhoto, "Beto Sin Foto", "600222222", null)
    }

    private fun getPerson(id: Long): JsonNode {
        val result = mvc.perform(MockMvcRequestBuilders.get("/people/{id}", id)).andReturn()
        assertEquals(200, result.response.status, result.response.contentAsString)
        return jacksonObjectMapper().readTree(result.response.contentAsString)
    }

    private fun assertPerson(person: JsonNode, fullName: String, phone: String, photoPath: String?) {
        assertEquals(
            setOf(
                "id", "fullName", "phone", "photoPath", "federated",
                "groupId", "groupName", "tags", "playedInstrumentTypes"
            ),
            person.fieldNames().asSequence().toSet(),
            "the photo field is added without renaming or dropping any existing field: $person"
        )
        assertEquals(fullName, person.get("fullName").asText())
        assertEquals(phone, person.get("phone").asText())
        assertFalse(person.get("federated").asBoolean())
        assertEquals(GROUP_ID, person.get("groupId").asLong())
        assertEquals("Photo Section", person.get("groupName").asText())
        assertTrue(person.get("tags").isArray)
        assertEquals(0, person.get("tags").size())
        assertTrue(person.get("playedInstrumentTypes").isArray)
        assertEquals(0, person.get("playedInstrumentTypes").size())
        val reportedPhoto = person.get("photoPath")
        if (photoPath == null) {
            assertTrue(reportedPhoto.isNull, "a member without a photo reports null, not a placeholder: $person")
        } else {
            assertEquals(photoPath, reportedPhoto.asText())
        }
    }

    private companion object {
        const val GROUP_ID = 992101L
        const val PERSON_WITH_PHOTO = 992201L
        const val PERSON_WITHOUT_PHOTO = 992202L
    }
}
