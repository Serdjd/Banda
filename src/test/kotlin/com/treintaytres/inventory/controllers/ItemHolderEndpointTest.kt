package com.treintaytres.inventory.controllers

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.treintaytres.auth.exceptions.GlobalExceptionHandler
import com.treintaytres.user.models.Role
import com.treintaytres.user.models.User
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.transaction.annotation.Transactional

/**
 * The item response names the active holder's id, so the client can return an item and
 * compute a member's holdings without matching display names.
 *
 * The fixture has one item held by an active assignment and one free item: a response that
 * invented a holder id for the free item, or only exposed the name on the held one, would
 * fail here. The returned assignment is exercised through the real return route so the
 * active-assignment rule (`returned_at IS NULL`) is what clears the field.
 */
@SpringBootTest
@Transactional
class ItemHolderEndpointTest {

    @Autowired
    private lateinit var controller: ItemController

    @Autowired
    private lateinit var jdbc: JdbcTemplate

    private lateinit var mvc: MockMvc

    @BeforeEach
    fun seed() {
        section(GROUP_ID, "Sección de Cuerda")
        member(PERSON_HOLDER, "Ana Cesionaria", GROUP_ID)
        category(CATEGORY_ID, "T1", "Instrumentos de prueba")
        status(STATUS_AVAILABLE, "AVAILABLE")
        status(STATUS_ASSIGNED, "ASSIGNED")
        instrument(ASSIGNED_ITEM, "Clarín asignado", STATUS_ASSIGNED, 992101L)
        instrument(FREE_ITEM, "Clarín libre", STATUS_AVAILABLE, 992102L)
        actor(USER_ADMIN, "admin@holder.test", Role.ADMIN)
        assignment(ASSIGNED_ITEM, PERSON_HOLDER, USER_ADMIN)

        mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(GlobalExceptionHandler())
            .setMessageConverters(
                MappingJackson2HttpMessageConverter(jacksonObjectMapper().findAndRegisterModules())
            )
            .build()
    }

    @AfterEach
    fun clearSecurityContext() {
        SecurityContextHolder.clearContext()
    }

    @Test
    fun `an item with an active assignment reports the holder id on list detail and update`() {
        val listed = bodyOf(performGet("/items"), 200)
            .single { it.get("id").asLong() == ASSIGNED_ITEM }

        assertEquals(PERSON_HOLDER, listed.get("assignedToId").asLong(), "the list names the holder id: $listed")
        assertEquals("Ana Cesionaria", listed.get("assignedTo").asText(), "the holder name is unchanged: $listed")
        assertFalse(listed.get("assignedAt").isNull, "the assignment instant is unchanged: $listed")

        val detail = bodyOf(performGet("/items/{id}", ASSIGNED_ITEM), 200)

        assertEquals(PERSON_HOLDER, detail.get("assignedToId").asLong(), "the detail names the holder id: $detail")
        assertEquals("Ana Cesionaria", detail.get("assignedTo").asText(), "the holder name is unchanged: $detail")
        assertFalse(detail.get("assignedAt").isNull, "the assignment instant is unchanged: $detail")

        authenticateAs(USER_ADMIN, Role.ADMIN)
        val updated = bodyOf(
            performPut(
                "/items/{id}",
                mapOf("name" to "Clarín asignado", "categoryId" to CATEGORY_ID, "brand" to "Ejemplo"),
                ASSIGNED_ITEM
            ),
            200
        )

        assertEquals(PERSON_HOLDER, updated.get("assignedToId").asLong(), "the update names the holder id: $updated")
        assertEquals("Ana Cesionaria", updated.get("assignedTo").asText(), "the holder name is unchanged: $updated")
    }

    @Test
    fun `a free item reports a null holder id on list detail and creation`() {
        assertNullHolder(bodyOf(performGet("/items/{id}", FREE_ITEM), 200))
        assertNullHolder(
            bodyOf(performGet("/items"), 200).single { it.get("id").asLong() == FREE_ITEM }
        )

        authenticateAs(USER_ADMIN, Role.ADMIN)
        val created = bodyOf(
            performPost(
                "/items/instruments",
                mapOf("categoryId" to CATEGORY_ID, "name" to "Clarín nuevo", "brand" to "Ejemplo")
            ),
            201
        )

        assertNullHolder(created)
    }

    @Test
    fun `returning the active assignment clears the holder id`() {
        val before = bodyOf(performGet("/items/{id}", ASSIGNED_ITEM), 200)
        assertEquals(PERSON_HOLDER, before.get("assignedToId").asLong(), "the item starts held: $before")

        authenticateAs(USER_ADMIN, Role.ADMIN)
        val returned = bodyOf(
            mvc.perform(
                MockMvcRequestBuilders.put(
                    "/items/assignments/{personId}/{itemId}/return",
                    PERSON_HOLDER,
                    ASSIGNED_ITEM
                )
            ).andReturn(),
            200
        )
        assertFalse(returned.get("returnedAt").isNull, "the assignment was closed: $returned")

        assertNullHolder(bodyOf(performGet("/items/{id}", ASSIGNED_ITEM), 200))
        assertNullHolder(
            bodyOf(performGet("/items"), 200).single { it.get("id").asLong() == ASSIGNED_ITEM }
        )
    }

    private fun assertNullHolder(item: JsonNode) {
        assertTrue(item.has("assignedToId"), "the response always carries assignedToId: $item")
        assertTrue(item.get("assignedToId").isNull, "a free item has no holder id: $item")
        assertTrue(item.get("assignedTo").isNull, "a free item has no holder name: $item")
        assertTrue(item.get("assignedAt").isNull, "a free item has no assignment instant: $item")
    }

    private fun performGet(path: String, vararg pathVariables: Any): MvcResult =
        mvc.perform(MockMvcRequestBuilders.get(path, *pathVariables)).andReturn()

    private fun performPost(path: String, body: Map<String, Any?>): MvcResult =
        mvc.perform(
            MockMvcRequestBuilders.post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jacksonObjectMapper().writeValueAsString(body))
        ).andReturn()

    private fun performPut(path: String, body: Map<String, Any?>, vararg pathVariables: Any): MvcResult =
        mvc.perform(
            MockMvcRequestBuilders.put(path, *pathVariables)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jacksonObjectMapper().writeValueAsString(body))
        ).andReturn()

    private fun bodyOf(result: MvcResult, expectedStatus: Int): JsonNode {
        assertEquals(expectedStatus, result.response.status, result.response.contentAsString)
        return jacksonObjectMapper().readTree(result.response.contentAsString)
    }

    private fun section(id: Long, name: String) =
        jdbc.update("INSERT INTO \"group\" (id, name, active) VALUES (?, ?, true)", id, name)

    private fun member(id: Long, fullName: String, groupId: Long) =
        jdbc.update(
            "INSERT INTO person (id, fullname, phone, federated, group_id) VALUES (?, ?, ?, false, ?)",
            id, fullName, "600000001", groupId
        )

    private fun category(id: Long, code: String, name: String) =
        jdbc.update(
            "INSERT INTO category (id, code, name, type, active) VALUES (?, ?, ?, CAST(? AS item_category_type), true)",
            id, code, name, "INSTRUMENT"
        )

    private fun status(id: Long, name: String) =
        jdbc.update("INSERT INTO item_status (id, name, active) VALUES (?, ?, true)", id, name)

    private fun instrument(id: Long, name: String, statusId: Long, serialCode: Long) {
        jdbc.update(
            "INSERT INTO item (id, name, serial_code, category_id, status_id) VALUES (?, ?, ?, ?, ?)",
            id, name, serialCode, CATEGORY_ID, statusId
        )
        jdbc.update("INSERT INTO item_instrument (id, brand) VALUES (?, 'Ejemplo')", id)
    }

    private fun assignment(itemId: Long, personId: Long, assignedByUserId: Long) =
        jdbc.update(
            "INSERT INTO item_assignment (item_id, person_id, assigned_at, returned_at, assigned_by_user_id) " +
                "VALUES (?, ?, now() - interval '1 day', NULL, ?)",
            itemId, personId, assignedByUserId
        )

    private fun actor(userId: Long, email: String, role: Role) =
        jdbc.update(
            "INSERT INTO \"user\" (id, email, password, created_at, update_at, role, active, person_id) " +
                "VALUES (?, ?, 'secret', now(), now(), CAST(? AS role), true, NULL)",
            userId, email, role.name
        )

    private fun authenticateAs(userId: Long, role: Role) {
        val user = User().apply {
            id = userId
            email = "admin@holder.test"
            this.role = role
        }
        SecurityContextHolder.getContext().authentication =
            UsernamePasswordAuthenticationToken(user, null, user.authorities)
    }

    private companion object {
        const val GROUP_ID = 992001L
        const val PERSON_HOLDER = 992101L
        const val CATEGORY_ID = 992201L
        const val STATUS_AVAILABLE = 992301L
        const val STATUS_ASSIGNED = 992302L
        const val ASSIGNED_ITEM = 992401L
        const val FREE_ITEM = 992402L
        const val USER_ADMIN = 992501L
    }
}
